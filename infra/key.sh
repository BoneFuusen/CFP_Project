#!/bin/sh
set -e
openssl req -x509 -newkey rsa:2048 -nodes -days 365 -subj /CN=localhost -addext subjectAltName=DNS:localhost -out /etc/nginx/local.crt -keyout /etc/nginx/local.key 2>/dev/null
