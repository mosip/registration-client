#!/bin/bash
# Uninstalls the Registration Client UI automation (release registration-ui)
## Usage: ./delete.sh [kubeconfig]

if [ $# -ge 1 ] ; then
  export KUBECONFIG=$1
fi

function deleting_registration_ui() {
  NS=uitestrig
  while true; do
      read -p "Are you sure you want to delete the registration-ui helm release?(Y/n) " yn
      if [ "$yn" = "Y" ]
        then
          if [ -n "$( helm -n $NS list --all --filter '^registration-ui$' --short )" ]; then
            helm -n $NS delete registration-ui
          fi
          kubectl -n $NS delete --ignore-not-found=true secret registration-ui-secrets
          break
        else
          break
      fi
  done
  return 0
}

# set commands for error handling.
set -e
set -o errexit   ## set -e : exit the script if any statement returns a non-true return value
set -o nounset   ## set -u : exit the script if you try to use an uninitialised variable
set -o errtrace  # trace ERR through 'time command' and other functions
set -o pipefail  # trace ERR through pipes
deleting_registration_ui  # calling function
