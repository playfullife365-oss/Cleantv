# CleanVPN

Your own private VPN: a server you control and an Android app that connects to it with one tap.

Commercial VPNs route your traffic through their servers, so you have to trust them. CleanVPN runs on a
server **you** rent, so nobody else sits in the middle and nothing is logged. It uses
[WireGuard](https://www.wireguard.com/), the same modern, audited protocol that most commercial VPNs now use.

```
 phone ──(encrypted WireGuard tunnel)──▶ your server ──▶ internet
```

- `server/cleanvpn.sh` turns any Ubuntu, Debian or Fedora server into a VPN server and manages devices.
- `android/` is the CleanVPN app: a big connect button, live download/upload counters, several servers,
  and import by QR code, `.conf` file or paste.

## 1. Get a server

Rent the smallest Linux server (VPS) from any cloud provider, e.g. Hetzner, DigitalOcean, Vultr, Linode or
Oracle's free tier. About 1 GB RAM and Ubuntu 24.04 is plenty; this costs around $4–6 a month. Pick the
country you want your traffic to come out of.

If the provider has a firewall in its control panel, allow **UDP port 51820** in.

## 2. Install the VPN server

SSH into the server and run:

```sh
curl -fsSLO https://raw.githubusercontent.com/playfullife365-oss/Cleantv/claude/great-dijkstra-yrxubu/vpn/server/cleanvpn.sh
chmod +x cleanvpn.sh
sudo ./cleanvpn.sh install
```

(Or copy `server/cleanvpn.sh` there yourself.) It installs WireGuard, turns on forwarding and NAT, starts
the VPN at boot, and creates a first device called `phone`, printing its config and a QR code.

Manage devices (each phone, laptop or tablet gets its own):

```sh
sudo ./cleanvpn.sh add laptop      # new device: prints config + QR code
sudo ./cleanvpn.sh show phone      # print a device's QR code again
sudo ./cleanvpn.sh list            # devices and when they last connected
sudo ./cleanvpn.sh remove laptop   # revoke a lost device
sudo ./cleanvpn.sh uninstall
```

Options when installing: `CLEANVPN_PORT=443` (a different UDP port), `CLEANVPN_DNS="9.9.9.9"` (DNS servers
for clients), `CLEANVPN_ENDPOINT=vpn.example.com` (if you have a domain name pointing at the server).

## 3. Install the app

Download `app-release.apk` from the **cleanvpn-app** artifact of the latest GitHub Actions run (or build it,
below) and open it on your phone; allow installing from your browser or file manager when asked.

1. Tap **Add server → Scan QR code** and scan the code from `cleanvpn.sh`.
2. Tap the big button and allow the VPN request. The ring turns green: you're protected.
3. Optional kill switch: tap the shield at the top right. It opens Android's VPN settings, where
   **Always-on VPN** + **Block connections without VPN** stop any traffic leaking while the VPN is down.

Check it works: with the VPN on, a site like whatismyipaddress.com should show your server's IP.

The configs also work in the official WireGuard apps for iOS, macOS, Windows and Linux.

## Build the app

Requires JDK 17 and the Android SDK (platform 34).

```sh
cd vpn/android
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest
```

## Security notes

- Each device has its own key pair plus a pre-shared key, so revoking one doesn't affect the others.
- Private keys live only on the server (`/etc/wireguard`, root-only) and on the device they belong to.
  Treat a device's config or QR code like a password.
- All IPv4 and IPv6 traffic and DNS go through the tunnel (`AllowedIPs = 0.0.0.0/0, ::/0`).
- The server keeps no logs of what you browse; WireGuard only remembers each device's last handshake time.
- Keep the server updated: `sudo apt update && sudo apt upgrade`.

## How it works

The app uses WireGuard's official Android tunnel library (`com.wireguard.android:tunnel`, Apache 2.0), which
runs `wireguard-go` inside Android's `VpnService`. QR scanning uses
[zxing-android-embedded](https://github.com/journeyapps/zxing-android-embedded) (Apache 2.0). Server configs
are stored only on the phone.
