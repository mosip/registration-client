# Registration Client UI automation (registration-test)

Helm chart that runs the Registration Client UI automation image
(`registration/registration-test/Dockerfile`) as a Kubernetes CronJob.
The image `ENTRYPOINT` (`entrypoint.sh`) is kept: it runs environment setup, the initial
launch and the Cucumber suite headless (JavaFX + Monocle, Mock MDS), and uploads the HTML
report to MinIO/S3.

Install it with [deploy/registration-test/install.sh](../../deploy/registration-test/README.md),
which copies the cluster ConfigMaps and Secrets and sets the environment hosts.

## Install
```sh
helm repo add mosip https://mosip.github.io/mosip-helm
helm -n uitestrig upgrade --install registration-test mosip/registration-test --version 0.0.1-develop
```

## Main values
| Value | Default | Description |
|---|---|---|
| `image.repository` / `image.tag` | `mosipqa/registration-test` / `develop` | Automation image |
| `crontime` | `0 3 * * *` | CronJob schedule |
| `args` | `[]` | `entrypoint.sh` mode: `all` (image default), `setup`, `initial` or `test` |
| `headless` | `true` | Sets `HEADLESS`; the entrypoint then forces `headless=Y` |
| `javaOpts` | `-Xms512m -Xmx2048m` | `JAVA_OPTS` for the client runs |
| `resources` | requests 1 CPU / 3500Mi, limits 2 CPU / 4Gi | |
| `extraEnvVarsCM` | `global`, `keycloak-host` | ConfigMaps passed with `envFrom` (before the chart's own ConfigMap) |
| `extraEnvVarsSecret` | `keycloak-client-secrets`, `s3`, `postgres-postgresql` | Secrets passed with `envFrom` |
| `optionalEnvVarsSecret` | `registration-test-secrets` | Secrets used when present (admin password) |
| `registrationtest.config` | hosts, DB URL, S3 settings | Suite settings, in a ConfigMap named after the release (no secrets) |
| `enable_insecure` | `false` | Trust the API and IAM hosts' certificates (no valid SSL) |
| `activeDeadlineSeconds` | empty | Stop a run that takes longer |
| `machineName` | release name | Machine name (pod hostname) registered and used by every run, max 32 characters |
| `mdsPartnerId` | `regclient_device_<namespace>` | Mock MDS device-provider partner ID (`setup.mds.partnerId`, max 36 characters) |

## How configuration reaches the suite
`entrypoint.sh` copies the image's `config.properties` and writes into it every environment
variable whose name is a `config.properties` key, contains a dot (`mosip.hostname`,
`setup.admin.password`), is one of the suite secrets (`mosip_admin_client_secret`,
`mosip_testrig_client_secret`, `mosip_pms_client_secret`, `postgres-password`), or starts
with `REG_CFG_`. ConfigMap and Secret keys arrive as environment variables through `envFrom`.
