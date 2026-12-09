#!/usr/bin/env bash
# CleanVPN server: turns a Linux server into your own private WireGuard VPN.
#
#   sudo ./cleanvpn.sh install          set up the server and make a first client called "phone"
#   sudo ./cleanvpn.sh add <name>       add a device; prints its config and a QR code
#   sudo ./cleanvpn.sh show <name>      print a device's config and QR code again
#   sudo ./cleanvpn.sh remove <name>    revoke a device
#   sudo ./cleanvpn.sh list             list devices and when each last connected
#   sudo ./cleanvpn.sh uninstall        stop the VPN and delete its configuration
#
# Settings you can override when installing (as environment variables):
#   CLEANVPN_PORT=51820  CLEANVPN_DNS="1.1.1.1, 1.0.0.1"  CLEANVPN_ENDPOINT=<public IP or hostname>
# shellcheck disable=SC2153  # ENDPOINT, PORT, DNS and SERVER_PUBLIC_KEY are loaded from cleanvpn.env
set -euo pipefail

WG_IF="${CLEANVPN_IF:-wg0}"
WG_DIR="${CLEANVPN_DIR:-/etc/wireguard}"
SERVER_CONF="$WG_DIR/$WG_IF.conf"
CLIENT_DIR="$WG_DIR/clients"
SETTINGS="$WG_DIR/cleanvpn.env"
NET4="10.8.0"           # clients get 10.8.0.2 – 10.8.0.254
NET6="fd42:42:42::"     # and fd42:42:42::2 – ::254, so IPv6 goes through the tunnel too

die() { echo "cleanvpn: $*" >&2; exit 1; }
need_root() { [[ $EUID -eq 0 ]] || die "run this as root (sudo $0 $*)"; }

valid_name() {
    [[ "$1" =~ ^[A-Za-z0-9_-]{1,15}$ ]] || die "name must be 1-15 letters, digits, '-' or '_'"
}

load_settings() {
    # Defines ENDPOINT, PORT, DNS and SERVER_PUBLIC_KEY.
    [[ -f "$SETTINGS" ]] || die "CleanVPN is not installed. Run: sudo $0 install"
    # shellcheck source=/dev/null
    source "$SETTINGS"
}

# Applies the server config to the running interface without dropping connected clients.
reload() {
    if ip link show "$WG_IF" >/dev/null 2>&1; then
        wg syncconf "$WG_IF" <(wg-quick strip "$WG_IF")
    fi
}

install_packages() {
    if command -v apt-get >/dev/null; then
        apt-get update -qq
        DEBIAN_FRONTEND=noninteractive apt-get install -y -qq wireguard-tools qrencode iptables curl >/dev/null
    elif command -v dnf >/dev/null; then
        dnf install -y -q wireguard-tools qrencode iptables curl
    else
        die "unsupported system: use Ubuntu, Debian or Fedora"
    fi
}

detect_endpoint() {
    if [[ -n "${CLEANVPN_ENDPOINT:-}" ]]; then echo "$CLEANVPN_ENDPOINT"; return; fi
    local ip
    ip=$(curl -4 -fsS --max-time 5 https://api.ipify.org 2>/dev/null || true)
    [[ -n "$ip" ]] || ip=$(ip -4 route get 1.1.1.1 | awk '{for(i=1;i<NF;i++) if($i=="src") print $(i+1)}')
    [[ -n "$ip" ]] || die "could not find this server's public IP; set CLEANVPN_ENDPOINT"
    echo "$ip"
}

cmd_install() {
    need_root install
    [[ -f "$SERVER_CONF" ]] && die "$SERVER_CONF already exists. To start over: sudo $0 uninstall"

    echo "Installing WireGuard..."
    install_packages

    local port="${CLEANVPN_PORT:-51820}"
    local dns="${CLEANVPN_DNS:-1.1.1.1, 1.0.0.1}"
    local endpoint nic
    endpoint=$(detect_endpoint)
    nic=$(ip -4 route show default | awk '{print $5; exit}')
    [[ -n "$nic" ]] || die "could not find the network interface for the default route"

    umask 077
    mkdir -p "$CLIENT_DIR"
    local server_key
    server_key=$(wg genkey)

    cat >"$SETTINGS" <<EOF
ENDPOINT="$endpoint"
PORT="$port"
DNS="$dns"
SERVER_PUBLIC_KEY="$(echo "$server_key" | wg pubkey)"
EOF

    # NAT the clients' traffic out of the server's internet interface.
    cat >"$SERVER_CONF" <<EOF
# Managed by cleanvpn.sh
[Interface]
Address = $NET4.1/24, ${NET6}1/64
ListenPort = $port
PrivateKey = $server_key
PostUp = iptables -t nat -A POSTROUTING -s $NET4.0/24 -o $nic -j MASQUERADE; iptables -I INPUT -p udp --dport $port -j ACCEPT; iptables -I FORWARD -i $WG_IF -j ACCEPT; iptables -I FORWARD -o $WG_IF -m state --state RELATED,ESTABLISHED -j ACCEPT; ip6tables -t nat -A POSTROUTING -s ${NET6}/64 -o $nic -j MASQUERADE || true; ip6tables -I FORWARD -i $WG_IF -j ACCEPT || true; ip6tables -I FORWARD -o $WG_IF -m state --state RELATED,ESTABLISHED -j ACCEPT || true
PostDown = iptables -t nat -D POSTROUTING -s $NET4.0/24 -o $nic -j MASQUERADE; iptables -D INPUT -p udp --dport $port -j ACCEPT; iptables -D FORWARD -i $WG_IF -j ACCEPT; iptables -D FORWARD -o $WG_IF -m state --state RELATED,ESTABLISHED -j ACCEPT; ip6tables -t nat -D POSTROUTING -s ${NET6}/64 -o $nic -j MASQUERADE || true; ip6tables -D FORWARD -i $WG_IF -j ACCEPT || true; ip6tables -D FORWARD -o $WG_IF -m state --state RELATED,ESTABLISHED -j ACCEPT || true
EOF

    cat >/etc/sysctl.d/99-cleanvpn.conf <<EOF
net.ipv4.ip_forward = 1
net.ipv6.conf.all.forwarding = 1
EOF
    sysctl -q -p /etc/sysctl.d/99-cleanvpn.conf

    systemctl enable --now "wg-quick@$WG_IF" >/dev/null
    echo "VPN server running on $endpoint, UDP port $port."
    echo "If your cloud provider has a firewall, open UDP port $port there too."
    echo
    cmd_add phone
}

next_free_host() {
    local used n
    used=$(grep -h '^AllowedIPs' "$SERVER_CONF" 2>/dev/null | grep -oE "$NET4\.[0-9]+" | awk -F. '{print $4}' || true)
    for ((n = 2; n <= 254; n++)); do
        grep -qx "$n" <<<"$used" || { echo "$n"; return; }
    done
    die "no free addresses left (253 devices max)"
}

cmd_add() {
    need_root add
    local name="${1:-}"
    [[ -n "$name" ]] || die "usage: $0 add <name>"
    valid_name "$name"
    load_settings
    [[ -f "$CLIENT_DIR/$name.conf" ]] && die "a device called '$name' already exists"

    umask 077
    local host key psk
    host=$(next_free_host)
    key=$(wg genkey)
    psk=$(wg genpsk)

    cat >>"$SERVER_CONF" <<EOF

### Client $name
[Peer]
PublicKey = $(echo "$key" | wg pubkey)
PresharedKey = $psk
AllowedIPs = $NET4.$host/32, ${NET6}$host/128
EOF

    cat >"$CLIENT_DIR/$name.conf" <<EOF
[Interface]
PrivateKey = $key
Address = $NET4.$host/32, ${NET6}$host/128
DNS = $DNS

[Peer]
PublicKey = $SERVER_PUBLIC_KEY
PresharedKey = $psk
Endpoint = $ENDPOINT:$PORT
AllowedIPs = 0.0.0.0/0, ::/0
PersistentKeepalive = 25
EOF

    reload
    echo "Added '$name'."
    cmd_show "$name"
}

cmd_show() {
    need_root show
    local name="${1:-}"
    [[ -n "$name" ]] || die "usage: $0 show <name>"
    valid_name "$name"
    local file="$CLIENT_DIR/$name.conf"
    [[ -f "$file" ]] || die "no device called '$name'"
    echo "Config file: $file"
    echo "--------------------------------------------------------------"
    cat "$file"
    echo "--------------------------------------------------------------"
    if command -v qrencode >/dev/null; then
        echo "Scan this in the CleanVPN app (or any WireGuard app):"
        qrencode -t ansiutf8 <"$file"
    fi
}

cmd_remove() {
    need_root remove
    local name="${1:-}"
    [[ -n "$name" ]] || die "usage: $0 remove <name>"
    valid_name "$name"
    [[ -f "$CLIENT_DIR/$name.conf" ]] || die "no device called '$name'"

    # Every section of the server config is separated by a blank line: drop the one for this device.
    local tmp
    tmp=$(mktemp)
    awk -v marker="### Client $name" 'BEGIN { RS = "" }
        index($0, marker "\n") != 1 { printf "%s%s", sep, $0; sep = "\n\n" } END { print "" }' \
        "$SERVER_CONF" >"$tmp"
    cat "$tmp" >"$SERVER_CONF"
    rm -f "$tmp" "$CLIENT_DIR/$name.conf"
    reload
    echo "Removed '$name'. That device can no longer connect."
}

cmd_list() {
    need_root list
    load_settings
    local file name pub last
    shopt -s nullglob
    local files=("$CLIENT_DIR"/*.conf)
    [[ ${#files[@]} -gt 0 ]] || { echo "No devices yet. Add one: sudo $0 add <name>"; return; }
    printf '%-16s %-14s %s\n' DEVICE ADDRESS "LAST CONNECTED"
    for file in "${files[@]}"; do
        name=$(basename "$file" .conf)
        pub=$(awk -v m="### Client $name" '$0==m{f=1} f && /^PublicKey/{print $3; exit}' "$SERVER_CONF")
        last=$(wg show "$WG_IF" latest-handshakes 2>/dev/null | awk -v k="$pub" '$1==k{print $2}' || true)
        if [[ -z "$last" || "$last" == 0 ]]; then last="never"; else last=$(date -d "@$last" '+%Y-%m-%d %H:%M'); fi
        printf '%-16s %-14s %s\n' "$name" "$(grep -oE "$NET4\.[0-9]+" "$file" | head -1)" "$last"
    done
}

cmd_uninstall() {
    need_root uninstall
    read -r -p "Delete the VPN and every device's config? [y/N] " answer
    [[ "$answer" == [yY]* ]] || { echo "Cancelled."; return; }
    systemctl disable --now "wg-quick@$WG_IF" 2>/dev/null || true
    rm -rf "$SERVER_CONF" "$CLIENT_DIR" "$SETTINGS" /etc/sysctl.d/99-cleanvpn.conf
    echo "CleanVPN removed."
}

case "${1:-}" in
    install) cmd_install ;;
    add) cmd_add "${2:-}" ;;
    show) cmd_show "${2:-}" ;;
    remove) cmd_remove "${2:-}" ;;
    list) cmd_list ;;
    uninstall) cmd_uninstall ;;
    *) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
