# Tikmetok on a Synology NAS

Three containers: Postgres, Keycloak (production mode) and the app. They listen on the NAS only
(127.0.0.1). DSM's reverse proxy gives them HTTPS with a free Let's Encrypt certificate:

| Students open | Reverse proxy forwards to |
|---|---|
| `https://HOST` | `http://localhost:8080` (the app) |
| `https://HOST:8443` | `http://localhost:8081` (Keycloak sign-in pages) |

`HOST` is your public name, for example `myname.synology.me` (Synology DDNS) or your own domain.

## The easy way: Tailscale (no router setup, no domain, no certificate work)

Tailscale gives the NAS a fixed HTTPS name like `nas.tail1234.ts.net` with a real certificate.
`tailscale serve` makes Tikmetok reachable for devices in your tailnet; `tailscale funnel` makes the
same addresses public, so students can open it without Tailscale. Funnel allows exactly the
ports 443, 8443 and 10000, which fits: the app on 443, the sign-in pages on 8443.

1. **Tailscale on the NAS:** Package Center → Tailscale, sign in. In the
   [admin console](https://login.tailscale.com/admin/dns) turn on **MagicDNS** and
   **HTTPS Certificates**. For public access also allow Funnel
   (Access controls → the `funnel` node attribute; the console offers it when you first run
   `tailscale funnel`).
   If `tailscale` is not found over SSH, use the package's copy:
   `/var/packages/Tailscale/target/bin/tailscale`.
2. **The NAS's name:** on the NAS, `tailscale status --self --json | grep DNSName`, e.g.
   `nas.tail1234.ts.net` (drop the final dot). That is `HOST` below.
3. **Container Manager** from Package Center, and SSH on (Control Panel → Terminal & SNMP).
4. Get the project onto the NAS with git, fill in `.env` and start it: steps 2–4 below, with
   `APP_URL=https://HOST` and `AUTH_URL=https://HOST:8443`.
5. **Connect Tailscale to the containers** (on the NAS, over SSH):

   ```sh
   # Only for devices in your tailnet:
   sudo tailscale serve --bg --https=443  http://127.0.0.1:8080
   sudo tailscale serve --bg --https=8443 http://127.0.0.1:8081
   # Or public, for students without Tailscale (same addresses):
   sudo tailscale funnel --bg --https=443  http://127.0.0.1:8080
   sudo tailscale funnel --bg --https=8443 http://127.0.0.1:8081
   sudo tailscale serve status
   ```

   Both settings survive reboots. `sudo tailscale serve reset` turns them off again.
6. Open `https://HOST`. Teachers sign in with `teacher` and `TEACHER_PASSWORD` from `.env`; students
   click **Register** and enter their Neptun code.

Skip the certificate, router and reverse-proxy steps (1 and 5) below; they are for a setup
with your own domain instead of Tailscale. The first HTTPS request can take a few seconds
while Tailscale gets the certificate.

## What you need

- DSM 7.2 or later with **Container Manager** installed (Package Center), and SSH enabled
  (Control Panel → Terminal & SNMP).
- An x86 (Intel/AMD) or 64-bit ARM model with at least 2 GB of RAM; 4 GB is comfortable.
  Check with `uname -m`: `x86_64` or `aarch64` is fine.
- A public name pointing to your home IP: Control Panel → External Access → DDNS, e.g. Synology's
  free `*.synology.me`.
- On your router, forward TCP **443** and **8443** to the NAS. Do not forward 8080/8081/5432.

## 1. Certificate

Control Panel → Security → Certificate → Add → *Get a certificate from Let's Encrypt*, for `HOST`.
(Port 80 must be forwarded to the NAS while Let's Encrypt checks the name, and for each renewal.)

## 2. Get the project onto the NAS with git

Synology's **Git Server** package (Package Center) serves git over SSH. Once:

1. Package Center → **Git Server**; open it and tick your user.
2. Create a shared folder `git` (Control Panel → Shared Folder), then over SSH make an empty
   repository in it:

   ```sh
   ssh USER@NAS 'git init --bare /volume1/git/tikmetok.git'
   ```
3. On your computer, add the NAS as a remote and push:

   ```sh
   git remote add nas ssh://USER@NAS/volume1/git/tikmetok.git
   git push nas main
   ```
4. On the NAS, check out a working copy to run it from:

   ```sh
   ssh USER@NAS 'git clone /volume1/git/tikmetok.git /volume1/docker/tikmetok'
   ```

## 3. Settings

```sh
ssh USER@NAS
cd /volume1/docker/tikmetok/deploy/nas
cp .env.example .env
vi .env
```

Set `APP_URL=https://HOST` and `AUTH_URL=https://HOST:8443`, and give each password a long random
value (`openssl rand -base64 24`). `TEACHER_PASSWORD` is the password of the `teacher` account.

The realm, with these passwords and addresses, is imported **only on the first start**. To change
them later, use the Keycloak admin console (`https://HOST:8443/admin`, user `admin`).

## 4. Start

```sh
cd /volume1/docker/tikmetok/deploy/nas
sudo docker compose up -d --build
sudo docker compose logs -f app      # Ctrl-C when you see "Started TikmetokApplication"
```

The first build takes a while on a NAS (Maven downloads and compiles). Keycloak needs about a
minute to start the first time.

## 5. Reverse proxy

Control Panel → Login Portal → Advanced → Reverse Proxy → Create, twice:

| Name | Source | Destination |
|---|---|---|
| tikmetok | HTTPS, `HOST`, port 443 | HTTP, `localhost`, port 8080 |
| tikmetok-auth | HTTPS, `HOST`, port 8443 | HTTP, `localhost`, port 8081 |

Then in Control Panel → Security → Certificate → Settings, pick the `HOST` certificate for both
rules. (Keycloak builds its links from `AUTH_URL`, so no extra proxy headers are needed.)

Open `https://HOST`. Students click **Register** on the sign-in page and enter their Neptun code.

### If the NAS can't build the image

Build it on your computer instead (Docker Desktop), for the NAS's CPU (`uname -m` on the NAS:
`x86_64` → `linux/amd64`, `aarch64` → `linux/arm64`), and copy the file over:

```sh
deploy/nas/build-image.sh linux/amd64
scp deploy/nas/tikmetok-app.tar.gz USER@NAS:/volume1/docker/tikmetok/   # or File Station
ssh USER@NAS
cd /volume1/docker/tikmetok/deploy/nas
sudo docker load -i ../tikmetok-app.tar.gz
sudo docker compose up -d --no-build
```

## Updating

```sh
git push nas main                                   # on your computer
ssh USER@NAS
cd /volume1/docker/tikmetok && git pull
cd deploy/nas && sudo docker compose up -d --build
```

Data stays in `deploy/nas/data` (`postgres`, `media`), which git ignores. New seed lessons
don't appear by themselves on a database that already has lessons: add them with
`tools/sync-lessons.py` (set `TIKMETOK_URL`, `KEYCLOAK_URL`, `TIKMETOK_PASSWORD`).

## Backups

Back up `/volume1/docker/tikmetok/deploy/nas/data` with Hyper Backup. For a consistent database
copy, add a dump first:

```sh
sudo docker compose exec -T db pg_dumpall -U tikmetok > /volume1/docker/tikmetok/backup.sql
```

## Good to know

- Anyone who can reach the site can register, and every new account is a student. To close
  registration, turn off *User registration* in the Keycloak admin console (Realm settings → Login).
- Repeated wrong passwords lock an account for a while (brute-force protection).
- The demo `student` account exists too, with `STUDENT_PASSWORD`. Delete it in the admin console
  if you don't need it.
