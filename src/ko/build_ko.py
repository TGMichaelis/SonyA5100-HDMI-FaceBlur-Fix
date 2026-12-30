#!/usr/bin/env python3
"""
build_ko.py — Standalone builder & offline verifier for a5100_nofacesmooth.ko
Target: Sony ILCE-5100 (a5100) Official Firmware v3.10
Kernel: 3.0.27_nl-rt106 SMP preempt mod_unload ARMv7
Target: av-cam.bin @ VA 0x43541000 (PA 0x83541000)
Patch : VA 0x4385bc00 (inside MARBLE: MOV)
        Stock  : 9d f8 26 a0  (ldrb.w sl, [sp, #0x26])  -> word 0xa026f89d
        Patched: 4f f0 00 0a  (mov.w  sl, #0)           -> word 0x0a00f04f
"""

import os
import struct
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
OUT_KO = os.path.join(REPO_ROOT, "release", "a5100_nofacesmooth.ko")

# Verified Sony a5100 v3.10 constants
AVCAM_BASE = 0x43541000
AVCAM_MAGIC_VA = 0x43541004
AVCAM_MAGIC_VAL = 0x4C49524F      # "ORIL"

CHECK_VA = 0x4385BBFC             # 8-byte signature check start
PATCH_VA = 0x4385BC00             # 4-byte aligned patch address
ORIG_WORD0 = 0x2B159923           # 0x4385bbfc: ldr r1,[sp,#0x8c]; cmp r3,#0x15
ORIG_WORD1 = 0xA026F89D           # 0x4385bc00: ldrb.w sl, [sp, #0x26]
PATCH_WORD1 = 0x0A00F04F          # 0x4385bc00: mov.w  sl, #0

CPU_CACHE_COHERENT_KERN_OFF = 0x10
MOD_NAME = "a5100_nofacesmooth"
VERMAGIC = "3.0.27_nl-rt106 SMP preempt mod_unload ARMv7 "

AL, EQ, NE = 0xE, 0x0, 0x1

def enc_push(reglist):
    return (AL << 28) | 0x092D0000 | reglist

def enc_pop(reglist):
    return (AL << 28) | 0x08BD0000 | reglist

def enc_mov_imm(rd, imm8, cond=AL):
    assert 0 <= imm8 <= 0xFF
    return (cond << 28) | 0x03A00000 | (rd << 12) | imm8

def enc_mvn_imm(rd, imm8, cond=AL):
    assert 0 <= imm8 <= 0xFF
    return (cond << 28) | 0x03E00000 | (rd << 12) | imm8

def enc_mov_reg(rd, rm, cond=AL):
    return (cond << 28) | 0x01A00000 | (rd << 12) | rm

def enc_add_imm(rd, rn, imm8, cond=AL):
    assert 0 <= imm8 <= 0xFF
    return (cond << 28) | 0x02800000 | (rn << 16) | (rd << 12) | imm8

def enc_cmp_reg(rn, rm, cond=AL):
    return (cond << 28) | 0x01500000 | (rn << 16) | rm

def enc_cmp_imm(rn, imm8, cond=AL):
    assert 0 <= imm8 <= 0xFF
    return (cond << 28) | 0x03500000 | (rn << 16) | imm8

def enc_ldr_imm(rt, rn, imm12=0, cond=AL):
    u = 1 if imm12 >= 0 else 0
    return (cond << 28) | 0x05100000 | (u << 23) | (rn << 16) | (rt << 12) | (abs(imm12) & 0xFFF)

def enc_str_imm(rt, rn, imm12=0, cond=AL):
    u = 1 if imm12 >= 0 else 0
    return (cond << 28) | 0x05000000 | (u << 23) | (rn << 16) | (rt << 12) | (abs(imm12) & 0xFFF)

def enc_blx_reg(rm, cond=AL):
    return (cond << 28) | 0x012FFF30 | rm

def enc_b(cur_off, target_off, link=False, cond=AL):
    delta = (target_off - (cur_off + 8)) >> 2
    assert -0x800000 <= delta <= 0x7FFFFF
    return (cond << 28) | (0x0B000000 if link else 0x0A000000) | (delta & 0xFFFFFF)

def enc_mcr(coproc, opc1, rt, crn, crm, opc2, cond=AL):
    return (cond << 28) | 0x0E000010 | (opc1 << 21) | (crn << 16) | (rt << 12) | (coproc << 8) | (opc2 << 5) | crm

INSN_DSB_SY = 0xF57FF04F
INSN_ISB_SY = 0xF57FF06F
INSN_BL_EXT = 0xEBFFFFFE


class ArmAsm:
    def __init__(self):
        self.words = []
        self.labels = {}
        self.fixups = []
        self.relocs = []

    @property
    def pos(self):
        return len(self.words) * 4

    def label(self, name):
        assert name not in self.labels
        self.labels[name] = self.pos

    def emit(self, word):
        self.words.append(word & 0xFFFFFFFF)

    def ldr_lit(self, rt, lit_label):
        self.fixups.append((len(self.words), "ldr_pc", lit_label, AL, rt))
        self.emit(0)

    def b(self, target_label, cond=AL):
        self.fixups.append((len(self.words), "b", target_label, cond, 0))
        self.emit(0)

    def bl_ext(self, sym_name):
        self.relocs.append((self.pos, 28, sym_name))
        self.emit(INSN_BL_EXT)

    def lit_word(self, name, val):
        self.label(name)
        self.emit(val)

    def lit_sym(self, name, sym_name, addend=0):
        self.label(name)
        self.relocs.append((self.pos, 2, sym_name))
        self.emit(addend)

    def finalize(self):
        for widx, kind, tgt, cond, rt in self.fixups:
            cur = widx * 4
            dst = self.labels[tgt]
            if kind == "b":
                self.words[widx] = enc_b(cur, dst, link=False, cond=cond)
            elif kind == "ldr_pc":
                delta = dst - (cur + 8)
                assert -4095 <= delta <= 4095
                self.words[widx] = enc_ldr_imm(rt, 15, delta, cond=cond)
        return b"".join(struct.pack("<I", w) for w in self.words)


def build_ko(out_path=OUT_KO):
    ro = bytearray()
    def add_str(s):
        off = len(ro)
        ro.extend(s.encode("ascii") + b"\x00")
        while len(ro) % 4:
            ro.append(0)
        return off

    off_str_ok = add_str("<6>a5100_nofacesmooth: patched MARBLE:MOV at 0x4385bc00 (mov.w sl, #0)\n")
    off_str_err_magic = add_str("<3>a5100_nofacesmooth: ABORT - ORIL magic mismatch (got 0x%08x)\n")
    off_str_err_sig = add_str("<3>a5100_nofacesmooth: ABORT - stock v3.10 signature mismatch (0x%08x 0x%08x)\n")
    off_str_err_stop = add_str("<3>a5100_nofacesmooth: ABORT - stop_machine failed (%d)\n")
    off_str_unload = add_str("<6>a5100_nofacesmooth: restored stock 0x4385bc00 and unloaded\n")
    rodata_bytes = bytes(ro)

    data_bytes = struct.pack("<III", 0, PATCH_WORD1, ORIG_WORD1)
    OFF_IS_PATCHED, OFF_PATCH_WORD, OFF_ORIG_WORD = 0, 4, 8

    a = ArmAsm()

    # 1. do_patch_cb(void *arg) -> int
    a.label("do_patch_cb")
    a.emit(enc_push((1 << 4) | (1 << 5) | (1 << 6) | (1 << 14)))
    a.ldr_lit(5, ".L_patch_va")
    a.emit(enc_ldr_imm(1, 0, 0))
    a.emit(enc_str_imm(1, 5, 0))
    a.emit(INSN_DSB_SY)
    a.emit(enc_mov_reg(0, 5))
    a.emit(enc_add_imm(1, 5, 4))
    a.ldr_lit(3, ".L_cpu_cache")
    a.emit(enc_ldr_imm(3, 3, CPU_CACHE_COHERENT_KERN_OFF))
    a.emit(enc_blx_reg(3))
    a.emit(enc_mov_imm(0, 0))
    a.emit(enc_mcr(15, 0, 0, 7, 1, 0))
    a.emit(INSN_DSB_SY)
    a.emit(INSN_ISB_SY)
    a.emit(enc_mov_imm(0, 0))
    a.emit(enc_pop((1 << 4) | (1 << 5) | (1 << 6) | (1 << 15)))
    a.lit_word(".L_patch_va", PATCH_VA)
    a.lit_sym(".L_cpu_cache", "cpu_cache", 0)
    do_patch_cb_size = a.pos - a.labels["do_patch_cb"]

    # 2. init_module(void) -> int
    a.label("init_module")
    a.emit(enc_push((1 << 4) | (1 << 5) | (1 << 6) | (1 << 14)))
    a.ldr_lit(3, ".L_magic_va")
    a.emit(enc_ldr_imm(1, 3, 0))
    a.ldr_lit(2, ".L_magic_val")
    a.emit(enc_cmp_reg(1, 2))
    a.b(".L_err_magic", NE)
    a.ldr_lit(4, ".L_check_va")
    a.emit(enc_ldr_imm(1, 4, 0))
    a.emit(enc_ldr_imm(2, 4, 4))
    a.ldr_lit(3, ".L_orig_w0")
    a.emit(enc_cmp_reg(1, 3))
    a.b(".L_err_sig", NE)
    a.ldr_lit(3, ".L_orig_w1")
    a.emit(enc_cmp_reg(2, 3))
    a.b(".L_err_sig", NE)
    a.ldr_lit(0, ".L_do_patch_cb")
    a.ldr_lit(1, ".L_patch_word_ptr")
    a.emit(enc_mov_imm(2, 0))
    a.bl_ext("stop_machine")
    a.emit(enc_cmp_imm(0, 0))
    a.b(".L_err_stop", NE)
    a.ldr_lit(5, ".L_is_patched_ptr")
    a.emit(enc_mov_imm(3, 1))
    a.emit(enc_str_imm(3, 5, 0))
    a.ldr_lit(0, ".L_str_ok")
    a.bl_ext("printk")
    a.emit(enc_mov_imm(0, 0))
    a.emit(enc_pop((1 << 4) | (1 << 5) | (1 << 6) | (1 << 15)))

    a.label(".L_err_magic")
    a.ldr_lit(0, ".L_str_err_magic")
    a.bl_ext("printk")
    a.emit(enc_mvn_imm(0, 21))
    a.emit(enc_pop((1 << 4) | (1 << 5) | (1 << 6) | (1 << 15)))

    a.label(".L_err_sig")
    a.ldr_lit(0, ".L_str_err_sig")
    a.bl_ext("printk")
    a.emit(enc_mvn_imm(0, 21))
    a.emit(enc_pop((1 << 4) | (1 << 5) | (1 << 6) | (1 << 15)))

    a.label(".L_err_stop")
    a.emit(enc_mov_reg(4, 0))
    a.ldr_lit(0, ".L_str_err_stop")
    a.emit(enc_mov_reg(1, 4))
    a.bl_ext("printk")
    a.emit(enc_mov_reg(0, 4))
    a.emit(enc_pop((1 << 4) | (1 << 5) | (1 << 6) | (1 << 15)))

    a.lit_word(".L_magic_va", AVCAM_MAGIC_VA)
    a.lit_word(".L_magic_val", AVCAM_MAGIC_VAL)
    a.lit_word(".L_check_va", CHECK_VA)
    a.lit_word(".L_orig_w0", ORIG_WORD0)
    a.lit_word(".L_orig_w1", ORIG_WORD1)
    a.lit_sym(".L_do_patch_cb", "do_patch_cb", 0)
    a.lit_sym(".L_patch_word_ptr", ".data", OFF_PATCH_WORD)
    a.lit_sym(".L_is_patched_ptr", ".data", OFF_IS_PATCHED)
    a.lit_sym(".L_str_ok", ".rodata", off_str_ok)
    a.lit_sym(".L_str_err_magic", ".rodata", off_str_err_magic)
    a.lit_sym(".L_str_err_sig", ".rodata", off_str_err_sig)
    a.lit_sym(".L_str_err_stop", ".rodata", off_str_err_stop)
    init_module_size = a.pos - a.labels["init_module"]

    # 3. cleanup_module(void)
    a.label("cleanup_module")
    a.emit(enc_push((1 << 4) | (1 << 14)))
    a.ldr_lit(4, ".L_exit_is_patched")
    a.emit(enc_ldr_imm(3, 4, 0))
    a.emit(enc_cmp_imm(3, 0))
    a.b(".L_exit_done", EQ)
    a.ldr_lit(0, ".L_exit_patch_cb")
    a.ldr_lit(1, ".L_orig_word_ptr")
    a.emit(enc_mov_imm(2, 0))
    a.bl_ext("stop_machine")
    a.emit(enc_mov_imm(3, 0))
    a.emit(enc_str_imm(3, 4, 0))
    a.ldr_lit(0, ".L_str_unload")
    a.bl_ext("printk")
    a.label(".L_exit_done")
    a.emit(enc_pop((1 << 4) | (1 << 15)))
    a.lit_sym(".L_exit_is_patched", ".data", OFF_IS_PATCHED)
    a.lit_sym(".L_exit_patch_cb", "do_patch_cb", 0)
    a.lit_sym(".L_orig_word_ptr", ".data", OFF_ORIG_WORD)
    a.lit_sym(".L_str_unload", ".rodata", off_str_unload)
    cleanup_module_size = a.pos - a.labels["cleanup_module"]

    text_bytes = a.finalize()

    modinfo_entries = [
        "license=GPL",
        "author=A5100 Clean HDMI Fix",
        "description=Disable unwanted MARBLE:MOV face skin smoothing on Sony a5100 v3.10 (RAM-only)",
        "depends=",
        "vermagic=" + VERMAGIC,
    ]
    modinfo_bytes = b"".join(s.encode("ascii") + b"\x00" for s in modinfo_entries)

    tm = bytearray(0x12C)
    name_b = MOD_NAME.encode("ascii") + b"\x00"
    tm[0x0C : 0x0C + len(name_b)] = name_b
    this_module_bytes = bytes(tm)

    SH_TEXT, SH_RODATA, SH_DATA, SH_THISMOD = 1, 3, 4, 6
    strtab = bytearray(b"\x00")
    def add_sym_str(s):
        if not s:
            return 0
        off = len(strtab)
        strtab.extend(s.encode("ascii") + b"\x00")
        return off

    STB_LOCAL, STB_GLOBAL = 0, 1
    STT_NOTYPE, STT_OBJECT, STT_FUNC, STT_SECTION = 0, 1, 2, 3

    sym_defs = [
        ("", 0, 0, STB_LOCAL, STT_NOTYPE, 0),
        ("", 0, 0, STB_LOCAL, STT_SECTION, SH_TEXT),
        ("", 0, 0, STB_LOCAL, STT_SECTION, SH_RODATA),
        ("", 0, 0, STB_LOCAL, STT_SECTION, SH_DATA),
        ("do_patch_cb", a.labels["do_patch_cb"], do_patch_cb_size, STB_LOCAL, STT_FUNC, SH_TEXT),
        ("init_module", a.labels["init_module"], init_module_size, STB_GLOBAL, STT_FUNC, SH_TEXT),
        ("cleanup_module", a.labels["cleanup_module"], cleanup_module_size, STB_GLOBAL, STT_FUNC, SH_TEXT),
        ("__this_module", 0, 0x12C, STB_GLOBAL, STT_OBJECT, SH_THISMOD),
        ("stop_machine", 0, 0, STB_GLOBAL, STT_NOTYPE, 0),
        ("cpu_cache", 0, 0, STB_GLOBAL, STT_NOTYPE, 0),
        ("printk", 0, 0, STB_GLOBAL, STT_NOTYPE, 0),
    ]
    FIRST_GLOBAL = 5
    sym_idx = {
        ".text": 1, ".rodata": 2, ".data": 3, "do_patch_cb": 4,
        "init_module": 5, "cleanup_module": 6, "__this_module": 7,
        "stop_machine": 8, "cpu_cache": 9, "printk": 10,
    }

    symtab_bytes = bytearray()
    for sname, sval, ssize, bind, stype, shndx in sym_defs:
        symtab_bytes.extend(struct.pack("<IIIBBH", add_sym_str(sname), sval, ssize, (bind << 4) | (stype & 0xF), 0, shndx))
    symtab_bytes = bytes(symtab_bytes)
    strtab_bytes = bytes(strtab)

    rel_text_bytes = b"".join(struct.pack("<II", off, (sym_idx[sname] << 8) | rtype) for off, rtype, sname in a.relocs)
    rel_tm_bytes = struct.pack(
        "<IIII",
        0xBC, (sym_idx["init_module"] << 8) | 2,
        0x124, (sym_idx["cleanup_module"] << 8) | 2,
    )

    sec_names = [
        "", ".text", ".rel.text", ".rodata", ".data", ".modinfo",
        ".gnu.linkonce.this_module", ".rel.gnu.linkonce.this_module",
        ".symtab", ".strtab", ".shstrtab",
    ]
    shstr = bytearray()
    sh_name_offs = []
    for n in sec_names:
        sh_name_offs.append(len(shstr))
        shstr.extend(n.encode("ascii") + b"\x00")
    shstrtab_bytes = bytes(shstr)

    SHT_NULL, SHT_PROGBITS, SHT_SYMTAB, SHT_STRTAB, SHT_REL = 0, 1, 2, 3, 9
    SHF_WRITE, SHF_ALLOC, SHF_EXECINSTR = 1, 2, 4

    sec_specs = [
        (0, SHT_NULL,     0,                         0, 0, 0,  0, b""),
        (1, SHT_PROGBITS, SHF_ALLOC | SHF_EXECINSTR, 0, 0, 16, 0, text_bytes),
        (2, SHT_REL,      0,                         8, 1, 4,  8, rel_text_bytes),
        (3, SHT_PROGBITS, SHF_ALLOC,                 0, 0, 4,  0, rodata_bytes),
        (4, SHT_PROGBITS, SHF_ALLOC | SHF_WRITE,     0, 0, 4,  0, data_bytes),
        (5, SHT_PROGBITS, SHF_ALLOC,                 0, 0, 1,  0, modinfo_bytes),
        (6, SHT_PROGBITS, SHF_ALLOC | SHF_WRITE,     0, 0, 4,  0, this_module_bytes),
        (7, SHT_REL,      0,                         8, 6, 4,  8, rel_tm_bytes),
        (8, SHT_SYMTAB,   0,                         9, FIRST_GLOBAL, 4, 16, symtab_bytes),
        (9, SHT_STRTAB,   0,                         0, 0, 1,  0, strtab_bytes),
        (10, SHT_STRTAB,  0,                         0, 0, 1,  0, shstrtab_bytes),
    ]

    buf = bytearray(52)
    shdrs = []
    for idx, stype, flags, link, info, align, entsize, data in sec_specs:
        if idx == 0:
            off = 0
        else:
            if align > 1:
                while len(buf) % align:
                    buf.append(0)
            off = len(buf)
            buf.extend(data)
        shdrs.append(struct.pack("<IIIIIIIIII", sh_name_offs[idx], stype, flags, 0, off, len(data), link, info, align, entsize))

    while len(buf) % 4:
        buf.append(0)
    shoff = len(buf)
    for sh in shdrs:
        buf.extend(sh)

    e_ident = b"\x7fELF\x01\x01\x01" + b"\x00" * 9
    buf[0:52] = e_ident + struct.pack("<HHIIIIIHHHHHH", 1, 40, 1, 0, 0, shoff, 0x05000000, 52, 0, 0, 40, len(shdrs), 10)

    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(buf)
    print(f"Built {out_path} ({len(buf)} bytes)")


if __name__ == "__main__":
    build_ko()
