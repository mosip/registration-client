#!/bin/bash
# Copy configmap and secret from one namespace to another.
# ./copy_cm_func.sh <resource> <configmap_name> <source_namespace> <destination_namespace> [name]
# Parameters:
#   resource: configmap|secret
#   name: Optional new name of the configmap or secret in destination namespace.  This may be needed if there is
#         clash of names
#
# The source is read first and the destination is replaced in place, so a failed read leaves the
# existing destination untouched. Only metadata.name and metadata.namespace are rewritten (jq),
# never the data.

if [ "$1" = "configmap" ]
then
  RESOURCE=configmap
elif [ "$1" = "secret" ]
then
  RESOURCE=secret
else
  echo "Incorrect resource $1. Exiting.."
  exit 1
fi

DEST_NAME=${5:-$2}

if ! SOURCE=$( kubectl -n "$3" get "$RESOURCE" "$2" -o json ); then
  echo "ERROR: Could not read $RESOURCE $2 from namespace $3; destination left unchanged."
  exit 1
fi

if ! DEST=$( jq --arg ns "$4" --arg name "$DEST_NAME" '.metadata = {name: $name, namespace: $ns}' <<< "$SOURCE" ); then
  echo "ERROR: Could not prepare $RESOURCE $DEST_NAME for namespace $4; destination left unchanged."
  exit 1
fi

if kubectl -n "$4" get "$RESOURCE" "$DEST_NAME" >/dev/null 2>&1; then
  kubectl -n "$4" replace -f - <<< "$DEST"
else
  kubectl -n "$4" create -f - <<< "$DEST"
fi
