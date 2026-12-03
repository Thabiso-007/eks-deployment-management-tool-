{{- define "eks-devops-portal.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "eks-devops-portal.fullname" -}}
{{- printf "%s-%s" .Release.Name (include "eks-devops-portal.name" .) | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "eks-devops-portal.labels" -}}
app.kubernetes.io/name: {{ include "eks-devops-portal.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/part-of: platform-tools
environment: {{ .Values.global.environment }}
{{- end -}}

{{- define "eks-devops-portal.serviceAccountName" -}}
{{- if .Values.serviceAccount.create -}}
{{- default (include "eks-devops-portal.fullname" .) .Values.serviceAccount.name -}}
{{- else -}}
{{- default "default" .Values.serviceAccount.name -}}
{{- end -}}
{{- end -}}
