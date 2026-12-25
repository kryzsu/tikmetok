# Installing Tikmetok on OpenShift

This guide installs Tikmetok into one OpenShift project, for example the free
[Red Hat Developer Sandbox](https://developers.redhat.com/developer-sandbox). The same files work on
any OpenShift 4 cluster. Students reach it over HTTPS on the cluster's own address, so you don't
need a domain, a certificate or any router setup.

## What gets installed

| Part | File | What it is |
|---|---|---|
| Postgres | `postgres.yaml` | One database server with two databases: `tikmetok` (lessons, progress) and `keycloak` (accounts). 2 GiB volume. |
| Keycloak | `keycloak.yaml` | Sign-in and self-registration with the Neptun code, in production mode. Accounts live in Postgres. Own HTTPS route. |
| App | `app.yaml` | Built in the cluster from `backend/Dockerfile`. 5 GiB volume for videos. Own HTTPS route. |

All three have startup, readiness and liveness probes. `deploy.sh` ties them together:

1. It creates the Secret `tikmetok` with four random passwords (database, Keycloak admin,
   `teacher`, `student`). It does this once and keeps them on later runs. They are never in git.
2. It creates the two routes and reads their host names. Those are the public addresses.
3. It stores the addresses in the ConfigMap `urls` and the realm file in the ConfigMap `realm`.
4. It applies the manifests.
5. It uploads `backend/` and builds the image in the cluster. The new image rolls out
   automatically.
6. It waits until everything is running and prints the addresses.

You can run it again at any time: that is also how you update.

## What you need

- An OpenShift project you can deploy into. In the Developer Sandbox you get one
  (`<username>-dev`) when you sign up.
- The `oc` command line tool on your computer: in the web console, **?** (top right) →
  **Command line tools**, or `brew install openshift-cli` on a Mac.
- `openssl` and `bash` (both come with macOS and Linux).
- This repository, checked out. The build uploads your local `backend/` folder, so what you have
  locally is what gets deployed, committed or not.

## 1. Log in

In the web console click your name (top right) → **Copy login command** → **Display token**, and
run the line it shows:

```sh
oc login --token=sha256~... --server=https://api.<cluster>:6443
oc project                    # shows the project you'll deploy into
oc project <name>             # only if you want a different one
```

Tokens expire (in the sandbox after about a day). If `oc` says *Unauthorized*, log in again.

## 2. Deploy

From the repository root:

```sh
deploy/openshift/deploy.sh
```

The first run takes 5–10 minutes: the build downloads Maven dependencies, and Keycloak
creates its tables on its first start. When it finishes, it prints:

```
Tikmetok:        https://tikmetok-<project>.apps.<cluster>
Teacher page:    https://tikmetok-<project>.apps.<cluster>/teacher.html
Keycloak admin:  https://keycloak-<project>.apps.<cluster>/admin   (user: admin)
```

## 3. Sign in

The passwords are in the Secret. Read them with:

```sh
oc extract secret/tikmetok --keys=teacher-password --to=-          # account "teacher"
oc extract secret/tikmetok --keys=keycloak-admin-password --to=-   # Keycloak admin console, user "admin"
```

- **Teacher:** open the teacher page and sign in as `teacher`. The **Students** tab shows each
  student's progress by Neptun code.
- **Students:** open the app address, click **Register**, and fill in the form, including the
  6-character Neptun code. Every new account is a student.

To give another person the teacher role: Keycloak admin console → realm *tikmetok* → Users →
the user → Role mapping → Assign role → `teacher`.

## Updating

After changing the code or lessons, run the script again:

```sh
deploy/openshift/deploy.sh
```

It keeps the passwords, the database and the videos, builds a new image and rolls it out.
To rebuild only the app:

```sh
oc start-build tikmetok --from-dir=backend --follow
```

**Lessons:** seed lessons are loaded only into an empty database. After the first start the
database is the live copy. To bring new or changed seed lessons into a running installation:

```sh
TIKMETOK_URL=https://tikmetok-<project>.apps.<cluster> \
KEYCLOAK_URL=https://keycloak-<project>.apps.<cluster>/realms/tikmetok \
TIKMETOK_PASSWORD="$(oc extract secret/tikmetok --keys=teacher-password --to=-)" \
tools/sync-lessons.py --dry-run          # look first, then run without --dry-run
```

This overwrites lessons edited on the teacher page with the seed version. See `tools/sync-lessons.py`.

**Realm file:** Keycloak imports `keycloak/tikmetok-realm.json` only once, when the realm
doesn't exist yet. Later changes to that file don't reach a running installation. Make them in the
Keycloak admin console instead.

## Checking on it

```sh
oc get pods                              # all three should be Running and 1/1 ready
oc logs deployment/tikmetok              # the app
oc logs deployment/keycloak
oc logs -f bc/tikmetok                   # the latest build
oc get events --sort-by=.lastTimestamp | tail -20
```

The web console's **Topology** view shows the same, grouped as *tikmetok*.

## Developer Sandbox limits

- **Idling:** pods are scaled down after about 12 hours without traffic. Bring them back with:

  ```sh
  oc scale deployment/db deployment/keycloak deployment/tikmetok --replicas=1
  ```
- **Expiry:** the sandbox ends after 30 days, and everything in it is deleted. Sign up again
  and rerun `deploy.sh`. Students would have to register again. For a whole term, use a
  permanent cluster.
- **Quota:** memory and storage are limited. This setup asks for about 1 GiB of memory
  (limits up to 2.5 GiB) and 7 GiB of storage, which fits. If a pod stays *Pending*, check
  `oc describe pod <name>`.

## Backups

```sh
oc exec deployment/db -- pg_dumpall -U postgres > tikmetok-backup.sql      # both databases
```

Restore into a fresh installation, before anyone uses it:

```sh
oc exec -i deployment/db -- psql -U postgres < tikmetok-backup.sql
oc rollout restart deployment/keycloak deployment/tikmetok
```

Uploaded videos are on the `media` volume. To copy them out:
`oc rsync $(oc get pod -l name=tikmetok -o name | cut -d/ -f2):/data/media ./media-backup`.

## Removing it

```sh
oc delete all,pvc,secret,configmap,route,imagestream,buildconfig -l app=tikmetok
```

This deletes the database and the videos too.

## Troubleshooting

| What you see | What to do |
|---|---|
| `Unauthorized` from `oc` | The token expired: log in again (step 1). |
| The build fails pulling `maven` or `eclipse-temurin` | Docker Hub rate limit: wait a while and run `oc start-build tikmetok --from-dir=backend --follow`. |
| A pod is in `CreateContainerConfigError` | The Secret or a ConfigMap is missing: run `deploy.sh` again. |
| Keycloak restarts during its first start | It needs up to a few minutes the first time. If it keeps restarting, check `oc logs deployment/keycloak --previous`. |
| The sign-in page says *Invalid parameter: redirect_uri* | The realm was imported with another address, for example after a route was renamed. Fix the client's *Valid redirect URIs* in the Keycloak admin console, or delete the `db` volume and redeploy for a fresh start. |
| The app page says the course could not load | `oc logs deployment/tikmetok`. Usually Keycloak isn't ready yet: wait a minute and reload. |
