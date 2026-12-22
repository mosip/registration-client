# Registration Client UI automation (registration-uitestrig)

## Introduction
Runs the Registration Client UI automation
([registration/registration-test](../../registration/registration-test))
on a MOSIP cluster as a daily CronJob. It uses the
[uitestrig](https://github.com/mosip/mosip-functional-tests/tree/develop/helm/uitestrig) chart
(`mosip/uitestrig`, version `0.0.1-develop`), installed as its own release `registration-ui` in
namespace `uitestrig`, next to the `uitestrig` release.

A run, headless:
* environment setup: operator users, the machine and the Mock MDS device key;
* the client's first start;
* the scenarios;
* the report upload to `S3/minio`, bucket `uitestrig`.

## Prerequisites
* In the cluster: configmaps `global` (namespace `default`), `keycloak-host` (`keycloak`), `s3` (`s3`);
  secrets `keycloak-client-secrets` (`keycloak`), `s3` (`s3`), `postgres-postgresql` (`postgres`).
* The password of the admin user `globaladmin`.
* `kubectl`, `helm` with the `mosip` repo, `jq`.
* The environment has a public domain and a valid SSL certificate.

## Install
```sh
./install.sh [kubeconfig]
```
The script:
* asks for the hour (0-23) of the daily run, and the postgres port (default `5432`);
* creates namespace `uitestrig` if it does not exist, and copies the configmaps and secrets above into it;
* asks for the `globaladmin` password and stores it in secret `registration-ui-secrets`
  (key `setup.admin.password`). The password is not passed to Helm. On a re-run the existing secret
  can be kept;
* runs `helm upgrade --install registration-ui mosip/uitestrig` with `values.yaml`, and sets these
  keys of configmap `registration-ui`:

| Suite key | Value |
|---|---|
| `mosip.hostname` | `mosip-api-internal-host` |
| `setup.admin.baseUrl` | `https://<mosip-api-internal-host>` |
| `setup.keycloak.url` | `https://<mosip-iam-external-host>/auth` |
| `regprc.db.url` | `jdbc:postgresql://<mosip-postgres-host>:<postgres port>/mosip_regprc` |
| `s3-user-key` | from configmap `s3` in namespace `s3` |

## Uninstall
```sh
./delete.sh [kubeconfig]
```
Removes the `registration-ui` release and the `registration-ui-secrets` secret.

## Run on demand
```sh
kubectl -n uitestrig create job --from=cronjob/cronjob-registration-ui-regclient registration-ui-manual-$(date +%s)
kubectl -n uitestrig logs -f job/<job-name>
```

## Notes
* **One machine for every run.** Every run registers and reuses one machine, named after the pod
  hostname `registration-ui`. The first run creates the machine and waits 15 minutes before the
  client's first start.
* **Other suite settings.** Add them to the module's `extraEnvVars` in `values.yaml` with the
  `REG_CFG_` prefix, for example `REG_CFG_scenariosToRun`.
* **Release-owned objects.** This release creates only `registration-ui` objects: configmap,
  CronJob, service account and cluster role. The configmaps `s3`, `db`, `uitestrig` and `scripts`
  belong to the `uitestrig` release.
