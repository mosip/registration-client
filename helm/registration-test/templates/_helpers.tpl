{{/*
Return the proper image name
*/}}
{{- define "registration-test.image" -}}
{{ include "common.images.image" (dict "imageRoot" .Values.image "global" .Values.global) }}
{{- end -}}

{{/*
Return the proper Docker Image Registry Secret Names
*/}}
{{- define "registration-test.imagePullSecrets" -}}
{{- include "common.images.pullSecrets" (dict "images" (list .Values.image) "global" .Values.global) -}}
{{- end -}}

{{/*
Create the name of the service account to use
*/}}
{{- define "registration-test.serviceAccountName" -}}
{{- if .Values.serviceAccount.create -}}
    {{ default (printf "%s" (include "common.names.fullname" .)) .Values.serviceAccount.name }}
{{- else -}}
    {{ default "default" .Values.serviceAccount.name }}
{{- end -}}
{{- end -}}

{{/*
Mock MDS device-provider partner ID (setup.mds.partnerId). Without it the suite uses
"regclient_device_" + the pod name, and Job pod names are longer than the 36 characters
PMS allows (PMS_PRT_052).
*/}}
{{- define "registration-test.mdsPartnerId" -}}
{{- if .Values.mdsPartnerId -}}
{{- .Values.mdsPartnerId | trunc 36 -}}
{{- else -}}
{{- printf "regclient_device_%s" (regexReplaceAll "[^A-Za-z0-9]" .Release.Namespace "_") | trunc 36 -}}
{{- end -}}
{{- end -}}

{{/*
Pod hostname, which the suite and the client use as the machine name. A Job pod's own
hostname is the pod name: longer than the client's 32-character audit columns, and new on
every run, so each run would register another machine.
*/}}
{{- define "registration-test.machineName" -}}
{{- .Values.machineName | default (include "common.names.fullname" .) | lower | trunc 32 | trimSuffix "-" -}}
{{- end -}}
