#!/bin/sh
# prometheus.yml.template의 ${APP_HOST}, ${MANAGEMENT_PORT}, ${NODE_EXPORTER_PORT}를 환경변수 값으로 바꿔 /tmp/prometheus.yml을 만들고 Prometheus를 띄운다.
set -e
sed -e "s|\${APP_HOST}|${APP_HOST}|g" \
    -e "s|\${MANAGEMENT_PORT}|${MANAGEMENT_PORT}|g" \
    -e "s|\${NODE_EXPORTER_PORT}|${NODE_EXPORTER_PORT}|g" \
    /etc/prometheus/prometheus.yml.template > /tmp/prometheus.yml
exec /bin/prometheus "$@"
