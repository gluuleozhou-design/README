# Set up your own server

Your server is a machine you control that stays on: a Raspberry Pi or spare PC at home, or a small rented Linux server. DUO on this PC connects to it through WireGuard. Websites then see the server's internet address instead of the one of the network you are on.

You need about 20 minutes, and three things must be true:

- The server runs WireGuard.
- The internet can reach it on one UDP port. This guide uses 51820.
- This PC has a profile for it: a small `.conf` file.

## The shortest route: your router

Some routers have a WireGuard server built in, for example recent FRITZ!Box models and routers running OpenWrt. Look for "VPN" or "WireGuard" in the router's settings, add a device, and download its configuration file. The router then takes care of ports and firewall itself, so you can skip to **Add the server to DUO**.

## 1. Install WireGuard

These steps are for Debian, Ubuntu and Raspberry Pi OS. Open a terminal on the server:

```
sudo apt update
sudo apt install -y wireguard iptables
```

Let the server pass traffic on to the internet:

```
echo 'net.ipv4.ip_forward=1' | sudo tee /etc/sysctl.d/99-wireguard.conf
sudo sysctl --system
```

## 2. Create the keys and both configurations

First find the address people outside your home can use to reach the server. A rented server has a fixed one. At home it is your router's public address, or a dynamic DNS name (see **A home address that changes**). Then open an administrator shell and set it:

```
sudo -i
SERVER=vpn.example.com
```

Paste this block in the same shell. It creates one key pair for the server and one for this PC, and writes both files:

```
cd /etc/wireguard && umask 077
wg genkey | tee server.key | wg pubkey > server.pub
wg genkey | tee pc.key | wg pubkey > pc.pub
NIC=$(ip route show default | awk '{print $5; exit}')

cat > wg0.conf <<EOF
[Interface]
Address = 10.8.0.1/24
ListenPort = 51820
PrivateKey = $(cat server.key)
PostUp = iptables -A FORWARD -i %i -j ACCEPT
PostUp = iptables -A FORWARD -o %i -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT
PostUp = iptables -t nat -A POSTROUTING -s 10.8.0.0/24 -o $NIC -j MASQUERADE
PostDown = iptables -D FORWARD -i %i -j ACCEPT
PostDown = iptables -D FORWARD -o %i -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT
PostDown = iptables -t nat -D POSTROUTING -s 10.8.0.0/24 -o $NIC -j MASQUERADE

[Peer]
PublicKey = $(cat pc.pub)
AllowedIPs = 10.8.0.2/32
EOF

cat > pc.conf <<EOF
[Interface]
PrivateKey = $(cat pc.key)
Address = 10.8.0.2/24
DNS = 9.9.9.9

[Peer]
PublicKey = $(cat server.pub)
Endpoint = $SERVER:51820
AllowedIPs = 0.0.0.0/0
PersistentKeepalive = 25
EOF
```

Start the server now and after every restart:

```
systemctl enable --now wg-quick@wg0
wg show
```

`wg show` should list the interface `wg0` listening on port 51820.

## 3. Open the port

**Firewall on the server.** If you use ufw:

```
ufw allow 51820/udp
```

**Rented server.** Also allow incoming UDP 51820 in the provider's own firewall or security group, if it has one.

**Server at home.** Your router has to pass the port on:

1. In the router's settings, give the server a fixed local address, often called "DHCP reservation". For example `192.168.1.20`.
2. Find "Port forwarding" and add a rule: protocol **UDP**, external port 51820, to `192.168.1.20`, port 51820.
3. Forward nothing else. WireGuard does not answer strangers, so this single open port is not visible to port scans.

## 4. Add the server to DUO

Copy `/etc/wireguard/pc.conf` to this PC in a safe way, such as `scp` or a USB stick. It contains a private key, so do not send it by e-mail or chat.

In DUO choose **Add a server**, then **Self-hosted**, and pick the file. Press **Test** on the Servers page: "Reachable" means the server answered with the right key. Then press Connect.

When it works, delete the copies of `pc.conf` and `pc.key`. DUO keeps its own encrypted copy.

At home, test from another network, such as your phone's hotspot. Many routers cannot reach their own public address from the inside.

## A home address that changes

Most home connections get a new public address now and then. A dynamic DNS name follows it. Many routers support this directly under "Dynamic DNS" or "DDNS". Use that name as the server address instead of the number.

## When the server cannot be reached from outside

Some providers share one public address between many customers (CGNAT). Port forwarding then has no effect. To check, compare the internet or WAN address on your router's status page with the public IP that DUO shows while disconnected. If they differ, or the router's address starts with 10 or lies between 100.64 and 100.127, you are behind CGNAT. You can:

- ask your internet provider for a public IPv4 address,
- use IPv6, if both your home and the networks you travel on have it,
- or run the server on a small rented machine instead.

## One profile per device

Never use the same profile on two devices at the same time: they will keep disconnecting each other. For another device create a new key pair, add a `[Peer]` section with the next address (`10.8.0.3/32`) to `wg0.conf`, and run `systemctl restart wg-quick@wg0`. To block a lost device, remove its section and restart.

## Only your home network, not all traffic

To reach devices at home while other traffic keeps using your normal connection, change `AllowedIPs` in the profile to your own networks, such as `10.8.0.0/24, 192.168.1.0/24`, and remove the `DNS` line. DUO then shows "Connected" rather than "Protected", because only those networks use the VPN.

## Getting the best speed

- **The server's upload speed is the limit.** Everything you download goes through your server, which has to send it on to you. A home connection with 30 Mbps upload gives you at most 30 Mbps, however fast your own network is. A rented server usually has far more.
- **Use a cable for the server,** not Wi-Fi.
- **Keep it close.** The further away the server is, the longer every website takes to start loading.
- **Send only what you need.** If the goal is to reach devices at home, use a profile for only your home network, as described above. All other traffic then keeps its normal speed.
- **An old Raspberry Pi can be the bottleneck.** Run `top` on it during a download. If the processor is fully busy, a newer device helps.

## If it does not connect

| What you see | What to check |
|---|---|
| The server did not answer | Port forwarding is UDP, not TCP. `wg show` lists wg0. The keys match. |
| Server name not found | A typing error in the name, or dynamic DNS is not set up yet. |
| Connected, but no websites load | IP forwarding is on, and `wg0.conf` names the right network card in the MASQUERADE lines. |
| It worked yesterday | Your home address changed. Set up dynamic DNS. |

On the server, `wg show` tells you when a device last completed a handshake.

A Windows PC can also act as the server, but sharing its connection takes extra network configuration that WireGuard for Windows does not do for you. A Raspberry Pi or a Linux machine is the easier choice.
