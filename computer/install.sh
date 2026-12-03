#!/bin/bash
# Put Herbarium Link on this computer (for this user): the service, its pairing script, and start it.
set -e
cd "$(dirname "$0")"
install -Dm755 herbarium-link "$HOME/.local/bin/herbarium-link"
install -Dm755 herbarium-link-pair "$HOME/.local/bin/herbarium-link-pair"
install -Dm644 herbarium-link.service "$HOME/.config/systemd/user/herbarium-link.service"
systemctl --user daemon-reload
systemctl --user enable --now herbarium-link.service
echo "Herbarium Link is running. Plug the phone in and run: herbarium-link-pair"
