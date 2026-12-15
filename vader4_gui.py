#!/usr/bin/env python3
"""Vader 4 Pro — configurador para Linux (GTK4).

Abas:
  LEDs     — cor fixa, arco-íris em fluxo, desligado, brilho, velocidade
  Botões   — mapear os botões extras C, Z, M1–M4
  Controle — informações, backup e restauração da configuração original
"""
import os
import sys
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import gi  # noqa: E402
gi.require_version("Gtk", "4.0")
gi.require_version("Gdk", "4.0")
from gi.repository import Gtk, Gdk, GLib  # noqa: E402

import vader4 as v  # noqa: E402
from probe import packet, CMD_DEVICE_INFO  # noqa: E402

BACKUP_DIR = v.BACKUP_DIR
FACTORY_LED = v.FACTORY_LED
FACTORY_CFG = v.FACTORY_CFG

# Arco-íris de fábrica (lido do controle), 5 quadros x 6 LEDs, escala 0-100
RAINBOW = [
    [(50, 50, 0), (0, 100, 0), (0, 50, 50), (0, 0, 100), (50, 0, 50), (100, 0, 0)],
    [(24, 76, 0), (0, 76, 24), (0, 0, 100), (24, 0, 76), (76, 0, 24), (76, 24, 0)],
    [(0, 100, 0), (0, 50, 50), (0, 50, 50), (50, 0, 50), (100, 0, 0), (50, 50, 0)],
    [(100, 0, 0), (50, 50, 0), (0, 100, 0), (0, 50, 50), (0, 0, 100), (50, 0, 50)],
    [(76, 24, 0), (24, 76, 0), (0, 76, 24), (0, 76, 24), (24, 0, 76), (76, 0, 24)],
]
LED_MODES = [("Cor fixa", "fixo"), ("Arco-íris em fluxo", "fluxo"), ("Desligado", "off")]
SWATCHES = ("ff0000", "ff8000", "ffff00", "00ff00", "00ffff", "0000ff", "8000ff", "ffffff")

# Destinos de mapeamento (índice do controle, rótulo)
TARGETS = [(v.UNMAPPED, "Padrão (sem mapear)")] + [
    (v.KEY_NAMES.index(k), lbl) for k, lbl in [
        ("A", "A"), ("B", "B"), ("X", "X"), ("Y", "Y"),
        ("LB", "LB"), ("RB", "RB"), ("LT", "LT"), ("RT", "RT"),
        ("L3", "L3 (clique analógico esq.)"), ("R3", "R3 (clique analógico dir.)"),
        ("UP", "D-pad cima"), ("DOWN", "D-pad baixo"), ("LEFT", "D-pad esquerda"), ("RIGHT", "D-pad direita"),
        ("START", "Start"), ("SELECT", "Select / Back"),
    ]
]
EXTRA_LABELS = {"C": "C", "Z": "Z", "M1": "M1 (traseiro)", "M2": "M2 (traseiro)",
                "M3": "M3 (traseiro)", "M4": "M4 (traseiro)"}


def make_rainbow(base, speed):
    data = bytearray(base)
    data[2], data[3], data[4] = 0, 0, len(RAINBOW)
    data[5] = speed
    data[7] = len(RAINBOW)
    data[8] = 1  # fluxo
    for f in range(v.LED_FRAMES):
        s = v.LED_HEADER + f * v.LEDS_PER_FRAME * 3
        frame = RAINBOW[f] if f < len(RAINBOW) else []
        for i in range(v.LEDS_PER_FRAME):
            data[s + i * 3:s + i * 3 + 3] = bytes(frame[i]) if i < len(frame) else bytes((0, 116, 255))
    return data


def read_info(dev):
    v.drain(dev)
    for _ in range(3):
        dev.write(packet(CMD_DEVICE_INFO))
        end = time.time() + 2
        while time.time() < end:
            p = dev.read(200)
            if p and len(p) > 26 and p[14] == 0xA5 and p[15] == 16:
                fw_l, fw_h = p[21], p[22]
                return {"modelo": p[16],
                        "firmware": f"{fw_h >> 4}.{fw_h & 15}.{fw_l >> 4}.{fw_l & 15}",
                        "conexao": "cabo USB"}
    raise IOError("o controle não respondeu ao pedido de informações")


def section(title):
    box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
    lb = Gtk.Label(label=title, xalign=0)
    lb.add_css_class("heading")
    box.append(lb)
    return box


class App(Gtk.Application):
    def __init__(self):
        super().__init__(application_id="local.vader4.config")
        self.busy = False
        self.cfg = None          # configuração de botões lida do controle
        self.action_widgets = []

    # ---------- montagem ----------
    def do_activate(self):
        if self.get_active_window():
            self.get_active_window().present()
            return
        css = Gtk.CssProvider()
        css_text = "".join(
            f"button.sw-{h} {{ background: #{h}; min-width: 28px; min-height: 28px; }}\n" for h in SWATCHES)
        if hasattr(css, "load_from_string"):  # GTK 4.12+
            css.load_from_string(css_text)
        else:
            css.load_from_data(css_text, -1)
        Gtk.StyleContext.add_provider_for_display(
            Gdk.Display.get_default(), css, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)

        win = Gtk.ApplicationWindow(application=self, title="Vader 4 Pro")
        win.set_default_size(440, 0)
        self.win = win

        stack = Gtk.Stack(transition_type=Gtk.StackTransitionType.CROSSFADE)
        stack.add_titled(self.build_leds(), "leds", "LEDs")
        stack.add_titled(self.build_buttons(), "buttons", "Botões")
        stack.add_titled(self.build_device(), "device", "Controle")
        switcher = Gtk.StackSwitcher(stack=stack)
        header = Gtk.HeaderBar()
        header.set_title_widget(switcher)
        win.set_titlebar(header)

        outer = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        for m in ("top", "bottom", "start", "end"):
            getattr(outer, f"set_margin_{m}")(18)
        outer.append(stack)
        self.status = Gtk.Label(label="", xalign=0, wrap=True)
        self.status.add_css_class("dim-label")
        outer.append(self.status)
        win.set_child(outer)

        win.present()
        self.update_led_sensitivity()
        self.run_task(self.do_read_all)

    def button(self, label, cb, primary=False):
        b = Gtk.Button(label=label)
        if primary:
            b.add_css_class("suggested-action")
        b.connect("clicked", cb)
        self.action_widgets.append(b)
        return b

    def build_leds(self):
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        grid = Gtk.Grid(column_spacing=12, row_spacing=10)
        box.append(grid)

        def row(text, widget, r):
            grid.attach(Gtk.Label(label=text, xalign=0), 0, r, 1, 1)
            widget.set_hexpand(True)
            grid.attach(widget, 1, r, 1, 1)

        self.mode = Gtk.DropDown.new_from_strings([m[0] for m in LED_MODES])
        self.mode.connect("notify::selected", lambda *_: self.update_led_sensitivity())
        row("Modo", self.mode, 0)

        if hasattr(Gtk, "ColorDialogButton"):  # GTK 4.10+
            self.color = Gtk.ColorDialogButton(dialog=Gtk.ColorDialog(with_alpha=False))
        else:
            self.color = Gtk.ColorButton(use_alpha=False)
        self.set_color("#ff0000")
        row("Cor", self.color, 1)

        self.bright = Gtk.Scale.new_with_range(Gtk.Orientation.HORIZONTAL, 0, 100, 1)
        self.bright.set_value(50)
        row("Brilho", self.bright, 2)

        self.speed = Gtk.Scale.new_with_range(Gtk.Orientation.HORIZONTAL, 0, 100, 1)
        self.speed.set_value(50)
        row("Velocidade", self.speed, 3)

        presets = Gtk.FlowBox(max_children_per_line=8, selection_mode=Gtk.SelectionMode.NONE)
        for h in SWATCHES:
            b = Gtk.Button()
            b.add_css_class(f"sw-{h}")
            b.set_tooltip_text("#" + h)
            b.connect("clicked", self.on_preset, h)
            self.action_widgets.append(b)
            presets.append(b)
        box.append(presets)

        btns = Gtk.Box(spacing=8, homogeneous=True)
        btns.append(self.button("Ler do controle", lambda *_: self.run_task(self.do_read_leds)))
        btns.append(self.button("Aplicar", self.on_apply_leds, primary=True))
        box.append(btns)
        return box

    def build_buttons(self):
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        hint = Gtk.Label(xalign=0, wrap=True, label=(
            "No modo XInput, M1–M4 no padrão não aparecem para os jogos. "
            "Mapeie cada um para um botão comum."))
        hint.add_css_class("dim-label")
        box.append(hint)

        grid = Gtk.Grid(column_spacing=12, row_spacing=8)
        box.append(grid)
        self.map_dd = {}
        labels = [t[1] for t in TARGETS]
        for r, key in enumerate(v.EXTRA_KEYS):
            grid.attach(Gtk.Label(label=EXTRA_LABELS[key], xalign=0), 0, r, 1, 1)
            dd = Gtk.DropDown.new_from_strings(labels)
            dd.set_hexpand(True)
            self.map_dd[key] = dd
            grid.attach(dd, 1, r, 1, 1)

        btns = Gtk.Box(spacing=8, homogeneous=True)
        btns.append(self.button("Ler do controle", lambda *_: self.run_task(self.do_read_buttons)))
        btns.append(self.button("Aplicar", self.on_apply_buttons, primary=True))
        box.append(btns)
        return box

    def build_device(self):
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=16)

        info = section("Informações")
        self.info_label = Gtk.Label(label="—", xalign=0, selectable=True)
        info.append(self.info_label)
        box.append(info)

        bk = section("Backup")
        lb = Gtk.Label(xalign=0, wrap=True, label=(
            "Salva LEDs e botões atuais em ~/.local/share/vader4/backups. "
            "“Restaurar original” volta à configuração lida no primeiro uso neste PC."))
        lb.add_css_class("dim-label")
        bk.append(lb)
        row = Gtk.Box(spacing=8, homogeneous=True)
        row.append(self.button("Salvar backup", lambda *_: self.run_task(self.do_backup)))
        row.append(self.button("Restaurar último backup", lambda *_: self.confirm(
            "Restaurar o último backup salvo?", self.do_restore_last)))
        bk.append(row)
        row2 = Gtk.Box(spacing=8, homogeneous=True)
        row2.append(self.button("Restaurar original", lambda *_: self.confirm(
            "Voltar LEDs e botões à configuração original?", self.do_restore_factory)))
        bk.append(row2)
        box.append(bk)
        return box

    # ---------- helpers de UI ----------
    def set_color(self, hexstr):
        rgba = Gdk.RGBA()
        rgba.parse(hexstr)
        self.color.set_rgba(rgba)

    def update_led_sensitivity(self):
        key = LED_MODES[self.mode.get_selected()][1]
        self.color.set_sensitive(key == "fixo")
        self.speed.set_sensitive(key == "fluxo")
        self.bright.set_sensitive(key != "off")

    def confirm(self, question, fn):
        if hasattr(Gtk, "AlertDialog"):  # GTK 4.10+
            dlg = Gtk.AlertDialog(message=question, buttons=["Cancelar", "Restaurar"],
                                  cancel_button=0, default_button=1)

            def done(d, res):
                try:
                    if d.choose_finish(res) == 1:
                        self.run_task(fn)
                except GLib.Error:
                    pass
            dlg.choose(self.win, None, done)
            return
        dlg = Gtk.MessageDialog(transient_for=self.win, modal=True, text=question,
                                buttons=Gtk.ButtonsType.OK_CANCEL)

        def resp(d, r):
            d.destroy()
            if r == Gtk.ResponseType.OK:
                self.run_task(fn)
        dlg.connect("response", resp)
        dlg.present()

    def run_task(self, fn, *args):
        if self.busy:
            return
        self.busy = True
        for w in self.action_widgets:
            w.set_sensitive(False)
        self.status.set_label("Comunicando com o controle…")

        def worker():
            try:
                dev = v.Dev()
            except SystemExit as e:
                GLib.idle_add(self.done, f"Controle não encontrado. {e}")
                return
            try:
                msg = fn(dev, *args)
            except Exception as e:
                msg = f"Erro: {e}"
            finally:
                dev.close()
            GLib.idle_add(self.done, msg)

        threading.Thread(target=worker, daemon=True).start()

    def done(self, msg):
        self.busy = False
        for w in self.action_widgets:
            w.set_sensitive(True)
        self.status.set_label(msg)
        return False

    # ---------- LEDs ----------
    def on_preset(self, _b, h):
        self.set_color("#" + h)
        self.mode.set_selected(0)
        self.on_apply_leds()

    def show_leds(self, data):
        m = data[8]
        self.mode.set_selected({5: 0, 1: 1, 0: 2}.get(m, 0))
        self.bright.set_value(data[6])
        self.speed.set_value(100 - min(data[5], 100))
        if m == 5:
            r, g, b = data[v.LED_HEADER:v.LED_HEADER + 3]
            self.set_color("#%02x%02x%02x" % tuple(round(c * 255 / 100) for c in (r, g, b)))
        return False

    def do_read_leds(self, dev):
        data = v.read_led(dev)
        GLib.idle_add(self.show_leds, data)
        return "LEDs lidos do controle."

    def on_apply_leds(self, *_):
        key = LED_MODES[self.mode.get_selected()][1]
        c = self.color.get_rgba()
        rgb = tuple(round(x * 255) for x in (c.red, c.green, c.blue))
        self.run_task(self.do_apply_leds, key, rgb, int(self.bright.get_value()), int(self.speed.get_value()))

    def do_apply_leds(self, dev, key, rgb, brightness, speed):
        cur = v.read_led(dev)
        if key == "fixo":
            new = v.make_steady(cur, rgb, brightness)
        elif key == "fluxo":
            new = make_rainbow(cur, 100 - speed)  # no controle, valor menor = mais rápido
            new[6] = brightness
        else:
            new = bytearray(cur)
            new[8] = v.MODE_OFF
        v.write_led(dev, new)
        ok = v.read_led(dev) == new
        return "LEDs aplicados e conferidos." if ok else "LEDs aplicados, mas a conferência falhou."

    # ---------- Botões ----------
    def show_buttons(self, cfg):
        self.cfg = cfg
        idx = {t[0]: i for i, t in enumerate(TARGETS)}
        for key, dd in self.map_dd.items():
            target = cfg[v.KEYMAP_OFFSET + v.KEY_NAMES.index(key) * 3]
            dd.set_selected(idx.get(target if target < 32 else v.UNMAPPED, 0))
        return False

    def do_read_buttons(self, dev):
        cfg = v.read_config(dev)
        GLib.idle_add(self.show_buttons, cfg)
        return "Botões lidos do controle."

    def on_apply_buttons(self, *_):
        wanted = {k: TARGETS[dd.get_selected()][0] for k, dd in self.map_dd.items()}
        self.run_task(self.do_apply_buttons, wanted)

    def do_apply_buttons(self, dev, wanted):
        cur = v.read_config(dev)
        new = bytearray(cur)
        for key, target in wanted.items():
            new[v.KEYMAP_OFFSET + v.KEY_NAMES.index(key) * 3] = target
        if new == cur:
            return "Nada mudou nos botões."
        v.write_config(dev, new)
        back = v.read_config(dev)
        GLib.idle_add(self.show_buttons, back)
        return "Botões aplicados e conferidos." if back == new else "Botões aplicados, mas a conferência falhou."

    # ---------- Controle ----------
    def do_read_all(self, dev):
        v.ensure_factory_backup(dev)
        info = read_info(dev)
        GLib.idle_add(self.info_label.set_label,
                      f"Modelo {info['modelo']} (Vader 4 Pro)\nFirmware {info['firmware']}\nConexão: {info['conexao']}")
        led = v.read_led(dev)
        GLib.idle_add(self.show_leds, led)
        cfg = v.read_config(dev)
        GLib.idle_add(self.show_buttons, cfg)
        return "Pronto. Configuração lida do controle."

    def do_backup(self, dev):
        os.makedirs(BACKUP_DIR, exist_ok=True)
        stamp = time.strftime("%Y%m%d-%H%M%S")
        led, cfg = v.read_led(dev), v.read_config(dev)
        with open(os.path.join(BACKUP_DIR, f"{stamp}-led.bin"), "wb") as f:
            f.write(led)
        with open(os.path.join(BACKUP_DIR, f"{stamp}-config.bin"), "wb") as f:
            f.write(cfg)
        return f"Backup salvo em ~/.local/share/vader4/backups/{stamp}-*.bin"

    def _restore(self, dev, led_path, cfg_path):
        led = bytearray(open(led_path, "rb").read())
        cfg = bytearray(open(cfg_path, "rb").read())
        if len(led) != v.LED_SIZE or len(cfg) != v.CFG_SIZE:
            raise IOError("arquivo de backup com tamanho inválido")
        v.write_led(dev, led)
        v.write_config(dev, cfg)
        led_ok, cfg_ok = v.read_led(dev) == led, v.read_config(dev) == cfg
        GLib.idle_add(self.show_leds, led)
        GLib.idle_add(self.show_buttons, cfg)
        return "Restaurado e conferido." if led_ok and cfg_ok else "Restaurado, mas a conferência falhou."

    def do_restore_factory(self, dev):
        return self._restore(dev, FACTORY_LED, FACTORY_CFG)

    def do_restore_last(self, dev):
        if not os.path.isdir(BACKUP_DIR):
            return "Nenhum backup salvo ainda."
        stamps = sorted({f.rsplit("-", 1)[0] for f in os.listdir(BACKUP_DIR) if f.endswith(".bin")})
        for s in reversed(stamps):
            led, cfg = (os.path.join(BACKUP_DIR, f"{s}-{n}.bin") for n in ("led", "config"))
            if os.path.exists(led) and os.path.exists(cfg):
                return self._restore(dev, led, cfg) + f" ({s})"
        return "Nenhum backup completo encontrado."


if __name__ == "__main__":
    App().run(None)
