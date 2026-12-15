#!/bin/sh
# Remove o configurador do Vader 4 Pro. Mantém os backups em ~/.local/share/vader4
# (apague a pasta à mão se não quiser mais).
set -e
DATA="${XDG_DATA_HOME:-$HOME/.local/share}"
rm -rf "$DATA/vader4/app"
rm -f "$HOME/.local/bin/vader4" "$HOME/.local/bin/vader4-gui" "$DATA/applications/vader4.desktop"
if [ -f /etc/udev/rules.d/70-flydigi-vader4.rules ]; then
    echo "Removendo a regra udev (vai pedir sua senha)…"
    sudo rm -f /etc/udev/rules.d/70-flydigi-vader4.rules
    sudo udevadm control --reload
fi
echo "Desinstalado. Backups mantidos em $DATA/vader4"
