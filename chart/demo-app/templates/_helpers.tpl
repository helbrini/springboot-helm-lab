{{/* Nom complet des ressources : <release>-demo-app */}}
{{- define "demo-app.fullname" -}}
{{- printf "%s-%s" .Release.Name .Chart.Name | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/* Labels communs à toutes les ressources */}}
{{- define "demo-app.labels" -}}
app.kubernetes.io/name: {{ .Chart.Name }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/version: {{ .Values.image.tag | default .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}

{{/* Labels de sélection (ne doivent jamais changer après l'installation) */}}
{{- define "demo-app.selectorLabels" -}}
app.kubernetes.io/name: {{ .Chart.Name }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end -}}

{{/* Nom du Secret utilisé : créé par le chart, ou déjà existant */}}
{{- define "demo-app.secretName" -}}
{{- if .Values.secret.create -}}
{{ include "demo-app.fullname" . }}-secret
{{- else -}}
{{ required "secret.existingName est obligatoire quand secret.create=false" .Values.secret.existingName }}
{{- end -}}
{{- end -}}
