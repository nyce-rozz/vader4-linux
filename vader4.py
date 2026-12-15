#!/usr/bin/env python3
"""Configurador do Flydigi Vader 4 Pro para Linux (modo XInput, cabo USB).

Uso:
  python3 vader4.py info
  python3 vader4.py led show
  python3 vader4.py led steady ff0000 [--brilho 0-100]
  python3 vader4.py led off
  python3 vader4.py led restore ~/.local/share/vader4/original-led.bin
  python3 vader4.py buttons show [--todos]
  python3 vader4.py buttons map M1 A        (ou 'none' para voltar ao padrão)
  python3 vader4.py buttons restore ~/.local/share/vader4/original-config.bin

Na primeira vez em cada PC, a configuração do controle é salva em
~/.local/share/vader4/original-*.bin antes de qualquer gravação.
"""
import argparse
import os
import shutil
import sys
import time

from probe import Dev, packet, collect, assemble, hx, CMD_DEVICE_INFO, CMD_READ_LED_CONFIG

CMD_WRITE_LED_DATA = 41
CMD_START_WRITE_LED = 42
LED_SIZE = 500
LED_HEADER = 20
LED_FRAMES = 16
LEDS_PER_FRAME = 10  # espaço no formato; o Vader 4 Pro usa os 6 primeiros
LEDS_USED = 6

MODES = ["desligado", "fluxo", "respiração", "gradiente", "reativo", "fixo"]
MODE_OFF, MODE_STEADY = 0, 5

# --- Configuração de botões ---
CMD_READ_CONFIG = 33
CMD_WRITE_CFG_DATA = 36
CMD_START_WRITE_CFG = 37
CFG_SIZE = 840
KEYMAP_OFFSET = 13   # 32 entradas de 3 bytes: [botão destino, tipo turbo, turbo]
KEY_NAMES = ["UP", "RIGHT", "DOWN", "LEFT", "A", "B", "SELECT", "X", "Y", "START",
             "LB", "RB", "LT", "RT", "L3", "R3", "C", "Z", "M1", "M2", "M3", "M4",
             "M5", "M6", "MENU", "?25", "?26", "HOME", "BACK", "?29", "?30", "?31"]
EXTRA_KEYS = ["C", "Z", "M1", "M2", "M3", "M4"]
UNMAPPED = 0xFF

# --- Pasta de dados do usuário (backups) ---
DATA_DIR = os.path.join(os.environ.get("XDG_DATA_HOME") or os.path.expanduser("~/.local/share"), "vader4")
BACKUP_DIR = os.path.join(DATA_DIR, "backups")
FACTORY_LED = os.path.join(DATA_DIR, "original-led.bin")
FACTORY_CFG = os.path.join(DATA_DIR, "original-config.bin")
_LEGACY = os.path.dirname(os.path.abspath(__file__))  # backups antigos ficavam ao lado do script


def ensure_factory_backup(dev):
    """Na primeira vez que o controle é usado neste PC, guarda a configuração atual como 'original'."""
    os.makedirs(DATA_DIR, exist_ok=True)
    for path, legacy, reader in ((FACTORY_LED, "backup-led.bin", read_led),
                                 (FACTORY_CFG, "backup-config.bin", read_config)):
        if os.path.exists(path):
            continue
        old = os.path.join(_LEGACY, legacy)
        if os.path.exists(old):
            shutil.copyfile(old, path)
        else:
            with open(path, "wb") as f:
                f.write(reader(dev))


def key_id(name):
    name = name.upper()
    if name in ("NONE", "PADRAO", "PADRÃO", "-"):
        return UNMAPPED
    if name not in KEY_NAMES or name.startswith("?"):
        raise argparse.ArgumentTypeError(f"botão desconhecido: {name}. Use: {', '.join(k for k in KEY_NAMES if not k.startswith('?'))}")
    return KEY_NAMES.index(name)


def drain(dev, max_s=1.5):
    """Descarta respostas atrasadas de pedidos anteriores."""
    end = time.time() + max_s
    while time.time() < end and dev.read(150) is not None:
        pass


def read_blocks(dev, request, reply_cmd, size, timeout=10.0, tries=3):
    """Pede um bloco de dados e espera até chegarem todos os pedaços de 10 bytes."""
    count = size // 10
    for _ in range(tries):
        drain(dev)
        dev.write(request)
        blocks = {}
        end = time.time() + timeout
        while len(blocks) < count and time.time() < end:
            p = dev.read(200)
            if p and len(p) > 26 and p[14] == 0xA5 and p[15] == reply_cmd and p[16] < count:
                blocks[p[16]] = p[17:27]
        if len(blocks) == count:
            return bytearray(b"".join(blocks[i] for i in range(count)))
    raise IOError(f"leitura incompleta ({len(blocks)}/{count} blocos)")


def read_config(dev):
    return read_blocks(dev, packet(CMD_READ_CONFIG, 0), 34, CFG_SIZE)


def describe_buttons(data, only_extra=True):
    for i, name in enumerate(KEY_NAMES):
        if only_extra and name not in EXTRA_KEYS:
            continue
        o = KEYMAP_OFFSET + i * 3
        target, ttype, turbo = data[o], data[o + 1], data[o + 2]
        dest = name + " (padrão)" if target >= 32 else KEY_NAMES[target]
        extra = f"  turbo tipo={ttype} vel={turbo}" if ttype or turbo else ""
        print(f"  {name:6} → {dest}{extra}")


def read_led(dev):
    return read_blocks(dev, packet(CMD_READ_LED_CONFIG, 0), 39, LED_SIZE)


def _wait_ack(dev, cmds, timeout=2.0):
    cmds = cmds if isinstance(cmds, tuple) else (cmds,)
    end = time.time() + timeout
    while time.time() < end:
        p = dev.read(100)
        if p and len(p) > 16 and p[14] == 0xA5 and p[15] in cmds:
            return p
    return None


def write_led(dev, data, config_id=0, verbose=False):
    """Envia os 500 bytes de LED: cabeçalho (42) + 50 blocos de 10 bytes (41)."""
    assert len(data) == LED_SIZE
    _write_blocks(dev, data, packet(CMD_START_WRITE_LED, config_id, LED_SIZE // 10),
                  CMD_START_WRITE_LED, CMD_WRITE_LED_DATA, CMD_WRITE_LED_DATA, verbose)


def write_config(dev, data, config_id=0, verbose=False):
    """Envia os 840 bytes de configuração: cabeçalho (37) + 84 blocos (36)."""
    assert len(data) == CFG_SIZE
    _write_blocks(dev, data, packet(CMD_START_WRITE_CFG, CFG_SIZE // 10, 0xA0, config_id),
                  (35, 37), CMD_WRITE_CFG_DATA, CMD_WRITE_CFG_DATA, verbose)


def _write_blocks(dev, data, start_pkt, start_ack, data_cmd, data_ack, verbose):
    count = len(data) // 10
    start_ack = start_ack if isinstance(start_ack, tuple) else (start_ack,)
    drain(dev)

    for attempt in range(3):
        dev.write(start_pkt)
        ack = _wait_ack(dev, start_ack)
        if ack:
            break
    else:
        raise IOError("o controle não confirmou o início da gravação")
    if verbose:
        print("início ok:", hx(ack[14:20]))

    for i in range(count):
        chunk = data[i * 10:(i + 1) * 10]
        pkt = bytearray(15)
        pkt[0], pkt[1] = 0xA5, data_cmd
        pkt[2:12] = chunk
        pkt[12], pkt[13] = 0xA0, i
        pkt[14] = sum(pkt[:14]) & 0xFF
        for attempt in range(3):
            dev.write(bytes(pkt))
            ack = _wait_ack(dev, data_ack)
            if ack:
                break
        else:
            raise IOError(f"o controle não confirmou o bloco {i}")
        if verbose:
            print(f"bloco {i:2d} ack:", hx(ack[14:20]))


def describe(data):
    m = data[8]
    print(f"modo={MODES[m] if m < len(MODES) else m}  brilho={data[6]}  velocidade={data[5]}  "
          f"quadros={data[7]}  loop={data[3]}..{data[4]}")
    for f in range(max(1, data[7])):
        s = LED_HEADER + f * LEDS_PER_FRAME * 3
        cores = [data[s + i * 3:s + i * 3 + 3] for i in range(LEDS_USED)]
        print(f"  quadro {f}: " + " ".join(f"({c[0]:3},{c[1]:3},{c[2]:3})" for c in cores))


def make_steady(base, rgb, brightness=None):
    """Cor fixa nos 6 LEDs. rgb em 0-255 é convertido para a escala 0-100 do controle."""
    data = bytearray(base)
    r, g, b = (round(c * 100 / 255) for c in rgb)
    data[2] = 0        # tipo
    data[3] = 0        # loop início
    data[4] = 0        # loop fim
    data[8] = MODE_STEADY
    if brightness is not None:
        data[6] = brightness
    for f in range(LED_FRAMES):
        s = LED_HEADER + f * LEDS_PER_FRAME * 3
        for i in range(LEDS_PER_FRAME):
            data[s + i * 3:s + i * 3 + 3] = bytes((r, g, b)) if i < LEDS_USED else bytes(3)
    return data


def parse_color(s):
    s = s.lstrip("#")
    if len(s) != 6:
        raise argparse.ArgumentTypeError("use o formato RRGGBB, ex.: ff0000")
    return tuple(int(s[i:i + 2], 16) for i in (0, 2, 4))


def main():
    ap = argparse.ArgumentParser(description="Configurador do Flydigi Vader 4 Pro")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("info")
    led = sub.add_parser("led").add_subparsers(dest="led", required=True)
    led.add_parser("show")
    st = led.add_parser("steady")
    st.add_argument("cor", type=parse_color)
    st.add_argument("--brilho", type=int, choices=range(0, 101), metavar="0-100")
    led.add_parser("off")
    rs = led.add_parser("restore")
    rs.add_argument("arquivo")
    bt = sub.add_parser("buttons").add_subparsers(dest="bt", required=True)
    bs = bt.add_parser("show")
    bs.add_argument("--todos", action="store_true", help="mostra todos os botões, não só os extras")
    bm = bt.add_parser("map", help="ex.: buttons map M1 A   (use 'none' para voltar ao padrão)")
    bm.add_argument("botao", type=lambda s: s.upper(), choices=EXTRA_KEYS)
    bm.add_argument("destino", type=key_id)
    br = bt.add_parser("restore")
    br.add_argument("arquivo")
    ap.add_argument("-v", "--verbose", action="store_true")
    args = ap.parse_args()

    dev = Dev()
    try:
        if args.cmd != "info":
            ensure_factory_backup(dev)

        if args.cmd == "buttons":
            current = read_config(dev)
            if args.bt == "show":
                describe_buttons(current, only_extra=not args.todos)
                return
            if args.bt == "map":
                new = bytearray(current)
                new[KEYMAP_OFFSET + KEY_NAMES.index(args.botao) * 3] = args.destino
            else:
                new = bytearray(open(args.arquivo, "rb").read())
                if len(new) != CFG_SIZE:
                    sys.exit(f"{args.arquivo} tem {len(new)} bytes; esperado {CFG_SIZE}")
            write_config(dev, new, verbose=args.verbose)
            time.sleep(0.3)
            back = read_config(dev)
            if back == new:
                print("Gravado e conferido.")
            else:
                diff = [i for i in range(CFG_SIZE) if back[i] != new[i]]
                print(f"Gravado, mas a leitura difere em {len(diff)} bytes (posições {diff[:20]}...)")
            describe_buttons(back)
            return

        if args.cmd == "info":
            dev.write(packet(CMD_DEVICE_INFO))
            for p in collect(dev, {16}, 1.5)[:1]:
                fw_l, fw_h = p[21], p[22]
                print(f"modelo={p[16]}  firmware={fw_h >> 4}.{fw_h & 15}.{fw_l >> 4}.{fw_l & 15}")
            return

        current = read_led(dev)
        if args.led == "show":
            describe(current)
            return

        if args.led == "steady":
            new = make_steady(current, args.cor, args.brilho)
        elif args.led == "off":
            new = bytearray(current)
            new[8] = MODE_OFF
        else:
            new = bytearray(open(args.arquivo, "rb").read())
            if len(new) != LED_SIZE:
                sys.exit(f"{args.arquivo} tem {len(new)} bytes; esperado {LED_SIZE}")

        write_led(dev, new, verbose=args.verbose)
        time.sleep(0.3)
        back = read_led(dev)
        if back == new:
            print("Gravado e conferido.")
        else:
            diff = [i for i in range(LED_SIZE) if back[i] != new[i]]
            print(f"Gravado, mas a leitura difere em {len(diff)} bytes (posições {diff[:20]}...)")
        describe(back)
    finally:
        dev.close()


if __name__ == "__main__":
    main()
