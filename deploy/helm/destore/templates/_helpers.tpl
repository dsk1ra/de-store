{{- define "destore.labels" -}}
app.kubernetes.io/part-of: destore
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}

{{- define "destore.image" -}}
{{- $r := .root.Values.image -}}
{{- if $r.registry -}}{{ $r.registry }}/{{ end }}{{ $r.repository }}/{{ .name }}:{{ $r.tag }}
{{- end -}}
