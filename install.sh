#!/bin/sh
# Instalador do configurador do Flydigi Vader 4 Pro para Linux.
# Instala só para o seu usuário (~/.local). Pede sudo apenas para a regra udev
# e, se você aceitar, para instalar dependências que estiverem faltando.
set -e

SRC="$(cd "$(dirname "$0")" && pwd)"
APP_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/vader4/app"
BIN_DIR="$HOME/.local/bin"
DESKTOP_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
UDEV_RULE=/etc/udev/rules.d/70-flydigi-vader4.rules
SKIP_UDEV=0
[ "$1" = "--sem-udev" ] && SKIP_UDEV=1

say() { printf '\033[1m%s\033[0m\n' "$*"; }

# ---------- 1. Dependências ----------
missing=""
command -v python3 >/dev/null 2>&1 || missing="python"
if [ -z "$missing" ]; then
    python3 -c "import ctypes; ctypes.CDLL('libusb-1.0.so.0')" 2>/dev/null || missing="$missing libusb"
    python3 -c "import gi; gi.require_version('Gtk','4.0'); from gi.repository import Gtk" 2>/dev/null || missing="$missing gtk4"
fi

if [ -n "$missing" ]; then
    say "Faltando:$missing"
    pkgs=""
    if command -v pacman >/dev/null 2>&1; then
        mgr="sudo pacman -S --needed"; pkgs="python libusb gtk4 python-gobject"
    elif command -v apt-get >/dev/null 2>&1; then
        mgr="sudo apt-get install -y"; pkgs="python3 libusb-1.0-0 libgtk-4-1 gir1.2-gtk-4.0 python3-gi"
    elif command -v dnf >/dev/null 2>&1; then
        mgr="sudo dnf install -y"; pkgs="python3 libusb1 gtk4 python3-gobject"
    elif command -v zypper >/dev/null 2>&1; then
        mgr="sudo zypper install -y"; pkgs="python3 libusb-1_0-0 typelib-1_0-Gtk-4_0 python3-gobject"
    fi
    if [ -n "$pkgs" ]; then
        printf 'Instalar com "%s %s"? [s/N] ' "$mgr" "$pkgs"
        read -r ans
        case "$ans" in s|S|sim|y|Y) $mgr $pkgs ;; *) say "Instale as dependências e rode de novo."; exit 1 ;; esac
    else
        say "Distro não reconhecida. Instale: Python 3, libusb-1.0, GTK 4 e PyGObject."
        exit 1
    fi
fi

# ---------- 2. Arquivos do app ----------
mkdir -p "$APP_DIR" "$BIN_DIR" "$DESKTOP_DIR"
cp "$SRC/probe.py" "$SRC/vader4.py" "$SRC/vader4_gui.py" "$APP_DIR/"
# Backups antigos ao lado do script viram o "original" deste PC
for f in backup-led.bin backup-config.bin; do
    [ -f "$SRC/$f" ] && [ ! -f "$APP_DIR/$f" ] && cp "$SRC/$f" "$APP_DIR/" || true
done

cat > "$BIN_DIR/vader4" <<EOF
#!/bin/sh
exec python3 "$APP_DIR/vader4.py" "\$@"
EOF
cat > "$BIN_DIR/vader4-gui" <<EOF
#!/bin/sh
exec python3 "$APP_DIR/vader4_gui.py" "\$@"
EOF
chmod +x "$BIN_DIR/vader4" "$BIN_DIR/vader4-gui"

cat > "$DESKTOP_DIR/vader4.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Vader 4 Pro
Comment=Configurar LEDs e botões extras do Flydigi Vader 4 Pro
Exec=$BIN_DIR/vader4-gui
Icon=input-gaming
Terminal=false
Categories=Settings;HardwareSettings;
StartupWMClass=local.vader4.config
EOF
command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$DESKTOP_DIR" 2>/dev/null || true
say "App instalado em $APP_DIR"

# ---------- 3. Regra udev (acesso USB sem root) ----------
if [ "$SKIP_UDEV" = 1 ]; then
    say "Regra udev pulada (--sem-udev)."
elif [ -f "$UDEV_RULE" ] && cmp -s "$SRC/70-flydigi-vader4.rules" "$UDEV_RULE"; then
    say "Regra udev já instalada."
else
    say "Instalando a regra udev (vai pedir sua senha)…"
    sudo install -m644 "$SRC/70-flydigi-vader4.rules" "$UDEV_RULE"
    sudo udevadm control --reload
    sudo udevadm trigger
    say "Regra udev instalada. Desconecte e reconecte o controle."
fi

case ":$PATH:" in
    *":$BIN_DIR:"*) ;;
    *) say "Aviso: $BIN_DIR não está no seu PATH. Abra pelo menu ou adicione-o ao PATH." ;;
esac

say "Pronto! Abra \"Vader 4 Pro\" no menu de aplicativos ou rode: vader4-gui"
