#!/usr/bin/env python3
"""Diagnóstico SOMENTE LEITURA do Flydigi Vader 4 Pro (modo XInput).

Envia apenas comandos de leitura (info do aparelho, leitura de config,
leitura de LED) e mostra as respostas cruas. Não grava nada no controle.
Durante a execução o driver xpad é desligado da interface e religado no fim.
"""
import ctypes as C
import sys
import time

VID, PID = 0x045E, 0x028E
EP_OUT, EP_IN = 0x05, 0x81

CMD_DEVICE_INFO = 16
CMD_DONGLE_VERSION = 17
CMD_READ_CONFIG = 33
CMD_READ_LED_CONFIG = 38

lib = C.CDLL("libusb-1.0.so.0")
lib.libusb_open_device_with_vid_pid.restype = C.c_void_p
lib.libusb_open_device_with_vid_pid.argtypes = [C.c_void_p, C.c_uint16, C.c_uint16]
for name in ("libusb_set_auto_detach_kernel_driver", "libusb_claim_interface", "libusb_release_interface"):
    getattr(lib, name).argtypes = [C.c_void_p, C.c_int]
lib.libusb_close.argtypes = [C.c_void_p]
lib.libusb_interrupt_transfer.argtypes = [C.c_void_p, C.c_ubyte, C.c_void_p, C.c_int, C.POINTER(C.c_int), C.c_uint]
lib.libusb_get_string_descriptor_ascii.argtypes = [C.c_void_p, C.c_uint8, C.c_char_p, C.c_int]
lib.libusb_error_name.restype = C.c_char_p

LIBUSB_ERROR_TIMEOUT = -7


def packet(cmd, *args):
    pkg = bytearray(15)
    pkg[0] = 0xA5
    pkg[1] = cmd
    pkg[2:2 + len(args)] = bytes(args)
    pkg[14] = sum(pkg[:14]) & 0xFF  # checksum: soma dos 14 primeiros bytes
    return bytes(pkg)


class Dev:
    def __init__(self):
        if lib.libusb_init(None) != 0:
            sys.exit("libusb_init falhou")
        self.h = lib.libusb_open_device_with_vid_pid(None, VID, PID)
        if not self.h:
            sys.exit("Não consegui abrir o controle (045e:028e). Está conectado? "
                     "A regra udev está instalada (ou rodou com sudo)?")
        buf = C.create_string_buffer(64)
        lib.libusb_get_string_descriptor_ascii(self.h, 1, buf, 64)
        if buf.value != b"Flydigi":
            lib.libusb_close(self.h)
            sys.exit(f"O aparelho 045e:028e não é Flydigi (fabricante={buf.value!r}). Abortando.")
        lib.libusb_set_auto_detach_kernel_driver(self.h, 1)
        r = lib.libusb_claim_interface(self.h, 0)
        if r != 0:
            sys.exit(f"claim_interface falhou: {lib.libusb_error_name(r).decode()}")

    def write(self, data):
        n = C.c_int()
        buf = C.create_string_buffer(data, len(data))
        r = lib.libusb_interrupt_transfer(self.h, EP_OUT, buf, len(data), C.byref(n), 1000)
        if r != 0:
            raise IOError(lib.libusb_error_name(r).decode())

    def read(self, timeout_ms=200):
        n = C.c_int()
        buf = C.create_string_buffer(64)
        r = lib.libusb_interrupt_transfer(self.h, EP_IN, buf, 64, C.byref(n), timeout_ms)
        if r == LIBUSB_ERROR_TIMEOUT:
            return None
        if r != 0:
            raise IOError(lib.libusb_error_name(r).decode())
        return buf.raw[:n.value]

    def close(self):
        lib.libusb_release_interface(self.h, 0)  # auto-detach religa o xpad aqui
        lib.libusb_close(self.h)


def collect(dev, reply_cmds, seconds=2.0):
    """Lê pacotes por alguns segundos e devolve os que têm 0xA5 no byte 14."""
    out = []
    end = time.time() + seconds
    while time.time() < end:
        p = dev.read()
        if p and len(p) > 15 and p[14] == 0xA5 and p[15] in reply_cmds:
            out.append(p)
    return out


def hx(b):
    return " ".join(f"{x:02x}" for x in b)


def assemble(packets, cmd):
    """Junta os blocos de 10 bytes na ordem do índice (byte 16) e salva."""
    blocks = {}
    for p in packets:
        if p[15] == cmd:
            blocks.setdefault(p[16], p[17:27])
    data = b"".join(blocks[i] for i in sorted(blocks))
    ok = sorted(blocks) == list(range(len(blocks)))
    return data, ok


def save(name, data):
    with open(name, "wb") as f:
        f.write(data)
    print(f"  salvo em {name} ({len(data)} bytes)")


def main():
    dev = Dev()
    try:
        print("== Info do aparelho (cmd 16) ==")
        dev.write(packet(CMD_DEVICE_INFO))
        for p in collect(dev, {16}, 1.5)[:1]:
            print("cru:", hx(p))
            fw_l, fw_h = p[21], p[22]
            print(f"  device_id={p[16]}  mac={hx(p[17:21])}  firmware={fw_h >> 4}.{fw_h & 15}.{fw_l >> 4}.{fw_l & 15}")
            print(f"  bateria_raw={p[23]}  cpu_type={p[24]}  conexão={p[25]}  sensor={p[26]}")

        print("\n== Leitura de configuração (cmd 33, config 0) ==")
        dev.write(packet(CMD_READ_CONFIG, 0))
        pk = collect(dev, {32, 34}, 3.0)
        print(f"{len(pk)} pacotes recebidos")
        data, ok = assemble(pk, 34)
        print("  completo" if ok else "  ATENÇÃO: faltaram blocos")
        save("backup-config.bin", data)

        print("\n== Leitura de LED (cmd 38, config 0) ==")
        dev.write(packet(CMD_READ_LED_CONFIG, 0))
        pk = collect(dev, {39}, 3.0)
        print(f"{len(pk)} pacotes recebidos")
        data, ok = assemble(pk, 39)
        print("  completo" if ok else "  ATENÇÃO: faltaram blocos")
        save("backup-led.bin", data)
        if len(data) >= 20:
            modes = ["desligado", "fluxo", "respiração", "gradiente", "reativo", "fixo"]
            m = data[8]
            print(f"  versão={data[0]}.{data[1]}  modo={modes[m] if m < len(modes) else m}  "
                  f"velocidade={data[5]}  brilho={data[6]}  cores={data[7]}")
    finally:
        dev.close()


if __name__ == "__main__":
    main()
