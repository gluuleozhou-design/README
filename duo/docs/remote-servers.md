# Using a remote server

A remote server is run by someone else: a VPN provider, your workplace, or a friend. DUO does not operate any servers. You bring a WireGuard profile, a file ending in `.conf`, and DUO connects with it.

## Where a profile comes from

- **A VPN provider.** Look in your account for "WireGuard", "manual setup" or "router configuration". Providers that only offer their own app will not work with DUO.
- **Your workplace or school.** Ask the network administrator for a WireGuard profile for this PC.
- **A friend with a server.** They can add your PC with the "Set up your own server" guide.

## Free of charge

Some providers have a free plan that includes WireGuard profiles. Proton VPN is one: a free account can create and download them from its website. Choose Windows as the platform and one of the servers marked as free.

DUO has no agreement with any provider, and plans can change. Always check the provider's own website for what is free now, and be careful with unknown "free VPN" services: whoever runs the server is in a position to watch your traffic.

## Add it to DUO

1. Download the `.conf` file.
2. In DUO choose **Add a server**, then **Remote**, and pick the file.
3. Give it a name. Location, provider and "Free to use" are notes for yourself; DUO does not verify them.
4. Press **Test** on the Servers page. "Reachable" means the server answered.
5. Press Connect.

You can add as many profiles as you like, for example one per country.

## Getting the best speed

A VPN cannot be faster than your own internet connection: everything takes a detour through the server. How much you lose depends mostly on the server.

- **Choose a server close to you.** Add a few profiles and press **Find fastest** on the Servers page. DUO measures how quickly each one answers and selects the quickest.
- **Try another server when one is busy.** A server can answer quickly and still be crowded, which is common with free ones. The speed on the Overview page while you download something is the real measure.
- **Compare.** Run a speed test in your browser with DUO off, then on. If it is slow both times, the VPN is not the cause.
- **On Wi-Fi, try a cable or 5 GHz.** It helps with and without a VPN.

DUO picks the right packet size for your network by itself.

## What depends on the provider

- **Speed and availability.** Free servers are often busier. If one is slow, try another profile.
- **Privacy.** The operator can see which addresses you connect to and when. What they keep is up to them, so read their privacy policy.
- **Limits.** Many plans limit the number of devices connected at once.
- **Expiry.** Some profiles stop working after a while. Download a new one and replace the old server in DUO.

A VPN does not make you anonymous. Websites can still recognise you by your account, cookies or browser.

## If it does not connect

- **The server did not answer.** The profile may have expired, or the server was retired. Create a new one.
- **It works at home but not elsewhere.** Some hotel, school and office networks block VPN traffic. Try another network, or a profile that uses a different port if your provider offers one.
- **Do not use the same profile on two devices at once.** They will keep disconnecting each other.
