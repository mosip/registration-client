# Registration Client UI automation (registration-test)

## Introduction
Runs the Registration Client UI automation (`mosipqa/registration-test`) on a MOSIP cluster as a
daily CronJob in namespace `uitestrig`, next to the admin and PMP UI test rigs: environment setup (users, machine, Mock MDS),
initial launch, then the Cucumber suite, headless. The HTML report is uploaded to MinIO/S3.

The chart is [helm/registration-test](../../helm/registration-test/README.md). The Registration
Client downloader (`helm/regclient`, `deploy/install.sh`) is separate and is not changed by this.

## Prerequisites
* `kubectl`, `helm` and `jq`, with the cluster kubeconfig (for example downloaded from Rancher).
* `helm repo add mosip https://mosip.github.io/mosip-helm`
* In the cluster: configmaps `global` (namespace `default`), `keycloak-host` (`keycloak`), `s3` (`s3`);
  secrets `keycloak-client-secrets` (`keycloak`), `s3` (`s3`), `postgres-postgresql` (`postgres`).
* The password of the admin user `globaladmin`.

## Install
```sh
./install.sh [kubeconfig]
```
The namespace is `uitestrig`; to use another one, set `NS` (also for `delete.sh`):
```sh
NS=registration-test ./install.sh
```
The script:
* asks for the hour (0-23) of the daily run, and whether the environment has a public domain
  and valid SSL certificate (`n` trusts the API and IAM hosts' certificates in the pod);
* creates namespace `uitestrig` if it does not exist and copies the configmaps and secrets above into it;
* asks for the `globaladmin` password and stores it in secret `registration-test-secrets`
  (key `setup.admin.password`). On a re-run it asks whether to keep the existing one;
* runs `helm upgrade --install registration-test mosip/registration-test` with `values.yaml`, and sets
  these from the `global` configmap:

| Suite key | Value |
|---|---|
| `mosip.hostname` | `mosip-api-internal-host` |
| `setup.admin.baseUrl` | `https://<mosip-api-internal-host>` |
| `setup.keycloak.url` | `https://<mosip-iam-external-host>/auth` |
| `regprc.db.url` | `jdbc:postgresql://<mosip-postgres-host>:5432/mosip_regprc` |
| `s3-host` | `http://minio.minio:9000` |
| `s3-user-key` | from configmap `s3` in namespace `s3` |
| `push-reports-to-s3` | `yes` |
| `s3-account` (report bucket) | `registration-test` |

Change the image tag, or other suite keys (for example `scenariosToRun`), in `values.yaml`.

## Uninstall
```sh
./delete.sh [kubeconfig]
```
Removes the Helm release and the `registration-test-secrets` secret.

## Run on demand
Create a job from the CronJob:
```sh
kubectl -n uitestrig create job --from=cronjob/registration-test registration-test-manual-$(date +%s)
kubectl -n uitestrig logs -f job/<job-name>
```

## Configuration and secrets
Pod environment variables are written into the suite's `config.properties` by `entrypoint.sh`
when the name is a `config.properties` key, contains a dot, is a suite secret, or starts with
`REG_CFG_`.

| Key | Source |
|---|---|
| `mosip.hostname`, `setup.admin.baseUrl`, `setup.keycloak.url`, `regprc.db.url`, `regprc.db.user` | configmap `registration-test` (chart, named after the release) |
| `s3-host`, `s3-user-key`, `s3-region`, `push-reports-to-s3`, `s3-account` | configmap `registration-test` (chart) |
| `mosip_admin_client_secret`, `mosip_testrig_client_secret`, `mosip_pms_client_secret` | secret `keycloak-client-secrets` |
| `s3-user-secret` | secret `s3` |
| `postgres-password` | secret `postgres-postgresql` |
| `setup.admin.password` | secret `registration-test-secrets` (install.sh) |
| `operatorPwd`, `supervisorUserpwd`, `reviewerpwd` | image defaults; to change them, add the keys to `registration-test-secrets` |
| other keys (`setup.regCenterId`, `setup.zoneCode`, `scenariosToRun`, ...) | image `config.properties`; override in `values.yaml` |

Don't commit passwords or client secrets to this folder.
