#!/bin/bash
# Installs the Registration Client UI automation as release registration-ui of the uitestrig chart
## Usage: ./install.sh [kubeconfig]

if [ $# -ge 1 ] ; then
  export KUBECONFIG=$1
fi

NS=uitestrig
RELEASE=registration-ui
CHART_VERSION=0.0.1-develop
COPY_UTIL=../copy_cm_func.sh
ADMIN_SECRET=registration-ui-secrets

function global_value() {
  local value
  value=$( kubectl -n default get cm global -o json | jq -r --arg key "$1" '.data[$key]' )
  if [ -z "$value" ] || [ "$value" = "null" ]; then
    echo "ERROR: $1 is not set in the global configmap; EXITING;" >&2
    exit 1
  fi
  echo "$value"
}

function installing_registration_ui() {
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

  read -p "Please enter the postgres port (default: 5432) : " POSTGRES_PORT
  POSTGRES_PORT=${POSTGRES_PORT:-5432}
  if ! [[ "$POSTGRES_PORT" =~ ^[0-9]{1,5}$ ]] || [ "$POSTGRES_PORT" -lt 1 ] || [ "$POSTGRES_PORT" -gt 65535 ]; then
     echo "ERROR: Postgres port $POSTGRES_PORT is not a valid port; EXITING;";
     exit 1;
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

  # Keep an istio-injection setting the namespace owner already chose; set it only when absent.
  if [ -z "$( kubectl get ns $NS -o jsonpath='{.metadata.labels.istio-injection}' )" ]; then
    echo Istio label
    kubectl label ns $NS istio-injection=disabled
  fi
  helm repo update

  echo Copy configmaps
  $COPY_UTIL configmap global default $NS
  $COPY_UTIL configmap keycloak-host keycloak $NS

  echo Copy secrets
  $COPY_UTIL secret keycloak-client-secrets keycloak $NS
  $COPY_UTIL secret s3 s3 $NS
  $COPY_UTIL secret postgres-postgresql postgres $NS

  # The suite logs in to the admin API as globaladmin to create the operator users and the
  # machine. Its password is kept in a Secret, never in git or in helm values; printf is a
  # shell builtin, so the password is not on any command line.
  ADMIN_PASSWORD=''
  if [ -n "$( kubectl -n $NS get secret $ADMIN_SECRET -o jsonpath='{.data.setup\.admin\.password}' 2>/dev/null )" ]; then
    read -p "Secret $ADMIN_SECRET exists. Keep its admin password? (Y/n) : " keep
    if [ "$keep" = "n" ]; then
      read -rs -p "Please enter the password of the admin user globaladmin : " ADMIN_PASSWORD; echo
    fi
  else
    read -rs -p "Please enter the password of the admin user globaladmin : " ADMIN_PASSWORD; echo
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

  echo Installing $RELEASE
  helm -n $NS upgrade --install $RELEASE mosip/uitestrig \
  --version $CHART_VERSION \
  -f values.yaml \
  --set crontime="0 $time * * *" \
  --set-string "uitestrig.configmaps.registration-ui.mosip\.hostname=$API_INTERNAL_HOST" \
  --set-string "uitestrig.configmaps.registration-ui.setup\.admin\.baseUrl=https://$API_INTERNAL_HOST" \
  --set-string "uitestrig.configmaps.registration-ui.setup\.keycloak\.url=https://$IAM_HOST/auth" \
  --set-string "uitestrig.configmaps.registration-ui.regprc\.db\.url=jdbc:postgresql://$POSTGRES_HOST:$POSTGRES_PORT/mosip_regprc" \
  --set-string uitestrig.configmaps.registration-ui.s3-user-key="$S3_USER_KEY"

  echo Installed $RELEASE
  return 0
}

# set commands for error handling.
set -e
set -o errexit   ## set -e : exit the script if any statement returns a non-true return value
set -o nounset   ## set -u : exit the script if you try to use an uninitialised variable
set -o errtrace  # trace ERR through 'time command' and other functions
set -o pipefail  # trace ERR through pipes
installing_registration_ui   # calling function
