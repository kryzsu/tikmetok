#!/usr/bin/env bash
# Deploys Tikmetok into the current OpenShift project, or updates it.
#   oc login ...            (Copy login command in the web console)
#   oc project <name>       (optional: the project to use)
#   deploy/openshift/deploy.sh
# Safe to run again: passwords are made once and kept; each run builds and rolls out the app.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); repo=$(cd "$here/../.." && pwd)

oc whoami >/dev/null || { echo "Log in first: oc login ..."; exit 1; }
ns=$(oc project -q); echo "Project: $ns"

# 1. Passwords, made once and kept in the Secret "tikmetok" (never in git)
if ! oc get secret tikmetok >/dev/null 2>&1; then
  pw() { openssl rand -base64 24 | tr -d '/+=' | cut -c1-24; }
  oc create secret generic tikmetok \
    --from-literal=db-password="$(pw)" --from-literal=keycloak-admin-password="$(pw)" \
    --from-literal=teacher-password="$(pw)" --from-literal=student-password="$(pw)"
  oc label secret tikmetok app=tikmetok
fi

# 2. Routes first: their host names are the public addresses
oc apply -f "$here/keycloak.yaml" -f "$here/app.yaml" -l tikmetok/part=route
app_url="https://$(oc get route tikmetok -o jsonpath='{.spec.host}')"
auth_url="https://$(oc get route keycloak -o jsonpath='{.spec.host}')"
oc create configmap urls --from-literal=app-url="$app_url" --from-literal=auth-url="$auth_url" \
  --dry-run=client -o yaml | oc label -f - --local app=tikmetok -o yaml | oc apply -f -
oc create configmap realm --from-file="$repo/keycloak/tikmetok-realm.json" \
  --dry-run=client -o yaml | oc label -f - --local app=tikmetok -o yaml | oc apply -f -

# 3. Everything else
oc apply -f "$here/postgres.yaml" -f "$here/keycloak.yaml" -f "$here/app.yaml"

# 4. Build the app image in the cluster from backend/ (the Dockerfile there); the new image rolls out
oc start-build tikmetok --from-dir="$repo/backend" --exclude='(^|/)(target|data)(/|$)' --follow

oc rollout status deployment/db --timeout=5m
oc rollout status deployment/keycloak --timeout=10m
oc rollout status deployment/tikmetok --timeout=10m

cat <<END

Tikmetok:        $app_url
Teacher page:    $app_url/teacher.html
Keycloak admin:  $auth_url/admin   (user: admin)

Passwords (teacher account, Keycloak admin):
  oc extract secret/tikmetok --keys=teacher-password --to=-
  oc extract secret/tikmetok --keys=keycloak-admin-password --to=-
END
