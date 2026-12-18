#!/bin/bash
# Installs the Registration Client UI automation (registration-test) as a CronJob
## Usage: ./install.sh [kubeconfig]

if [ $# -ge 1 ] ; then
  export KUBECONFIG=$1
fi

NS=registration-test
CHART_VERSION=0.0.1-develop
COPY_UTIL=../copy_cm_func.sh
ADMIN_SECRET=registration-test-secrets

function global_value() {
  local value
  value=$( kubectl -n default get cm global -o json | jq -r --arg key "$1" '.data[$key]' )
  if [ -z "$value" ] || [ "$value" = "null" ]; then
    echo "ERROR: $1 is not set in the global configmap; EXITING;" >&2
    exit 1
  fi
  echo "$value"
}

function installing_registration_test() {
  read -p "Please enter the time(hr) to run the cronjob every day (time: 0-23) : " time
  if [ -z "$time" ]; then
     echo "ERROR: Time cannot be empty; EXITING;";
     exit 1;
  fi
  if ! [ "$time" -eq "$time" ] 2>/dev/null; then
     echo "ERROR: Time $time is not a number; EXITING;";
     exit 1;
  fi
  if [ "$time" -gt 23 ] || [ "$time" -lt 0 ] ; then
     echo "ERROR: Time should be in range ( 0-23 ); EXITING;";
     exit 1;
  fi

  echo "Do you have public domain & valid SSL? (Y/n) "
  echo "Y: if you have public domain & valid ssl certificate"
  echo "n: if you don't have public domain & valid ssl certificate"
  read -p "" flag

  if [ -z "$flag" ]; then
    echo "'flag' was not provided; EXITING;"
    exit 1;
  fi
  ENABLE_INSECURE=''
  if [ "$flag" = "n" ]; then
    ENABLE_INSECURE='--set enable_insecure=true';
  fi

  API_INTERNAL_HOST=$( global_value mosip-api-internal-host )
  IAM_HOST=$( global_value mosip-iam-external-host )
  POSTGRES_HOST=$( global_value mosip-postgres-host )
  S3_USER_KEY=$( kubectl -n s3 get cm s3 -o json | jq -r '.data."s3-user-key"' )
  if [ -z "$S3_USER_KEY" ] || [ "$S3_USER_KEY" = "null" ]; then
    echo "ERROR: s3-user-key is not set in configmap s3 (namespace s3); EXITING;"
    exit 1
  fi

  echo Create $NS namespace
  kubectl create ns $NS --dry-run=client -o yaml | kubectl apply -f -

  echo Istio label
  kubectl label ns $NS istio-injection=disabled --overwrite
  helm repo update

  echo Copy configmaps
  $COPY_UTIL configmap global default $NS
  $COPY_UTIL configmap keycloak-host keycloak $NS

  echo Copy secrets
  $COPY_UTIL secret keycloak-client-secrets keycloak $NS
  $COPY_UTIL secret s3 s3 $NS
  $COPY_UTIL secret postgres-postgresql postgres $NS

  # The suite logs in to the admin API as setup.admin.userName (globaladmin) to create the
  # operator users and the machine. Its password is kept in a Secret, never in git or in
  # helm values; printf is a shell builtin, so the password is not on any command line.
  ADMIN_PASSWORD=''
  if kubectl -n $NS get secret $ADMIN_SECRET >/dev/null 2>&1; then
    read -p "Secret $ADMIN_SECRET exists. Keep its admin password? (Y/n) : " keep
    if [ "$keep" = "n" ]; then
      read -s -p "Please enter the password of the admin user globaladmin : " ADMIN_PASSWORD; echo
    fi
  else
    read -s -p "Please enter the password of the admin user globaladmin : " ADMIN_PASSWORD; echo
    if [ -z "$ADMIN_PASSWORD" ]; then
      echo "ERROR: Admin password cannot be empty; EXITING;"
      exit 1
    fi
  fi
  if [ -n "$ADMIN_PASSWORD" ]; then
    kubectl -n $NS create secret generic $ADMIN_SECRET \
      --from-env-file=<(printf 'setup.admin.password=%s\n' "$ADMIN_PASSWORD") \
      --dry-run=client -o yaml | kubectl -n $NS apply -f -
  fi

  echo Installing registration-test
  helm -n $NS upgrade --install registration-test mosip/registration-test \
  --version $CHART_VERSION \
  -f values.yaml \
  --set crontime="0 $time * * *" \
  --set-string registrationtest.configmaps.s3.s3-host='http://minio.minio:9000' \
  --set-string registrationtest.configmaps.s3.s3-user-key="$S3_USER_KEY" \
  --set-string "registrationtest.configmaps.registration-test.mosip\.hostname=$API_INTERNAL_HOST" \
  --set-string "registrationtest.configmaps.registration-test.setup\.admin\.baseUrl=https://$API_INTERNAL_HOST" \
  --set-string "registrationtest.configmaps.registration-test.setup\.keycloak\.url=https://$IAM_HOST/auth" \
  --set-string "registrationtest.configmaps.registration-test.regprc\.db\.url=jdbc:postgresql://$POSTGRES_HOST:5432/mosip_regprc" \
  --set-string registrationtest.configmaps.registration-test.push-reports-to-s3='yes' \
  $ENABLE_INSECURE

  echo Installed registration-test
  return 0
}

# set commands for error handling.
set -e
set -o errexit   ## set -e : exit the script if any statement returns a non-true return value
set -o nounset   ## set -u : exit the script if you try to use an uninitialised variable
set -o errtrace  # trace ERR through 'time command' and other functions
set -o pipefail  # trace ERR through pipes
installing_registration_test   # calling function
