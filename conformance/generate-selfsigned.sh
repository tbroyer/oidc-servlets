#!/bin/sh

openssl req -newkey rsa:3072 -x509 -days 3650 -noenc -subj /CN=conformance.localhost -addext authorityKeyIdentifier=keyid,issuer -addext basicConstraints=CA:FALSE -addext subjectAltName=DNS:localhost,DNS:conformance.localhost,DNS:localhost.emobix.co.uk,IP:127.0.0.1,IP:::1 -out conformance/selfsigned.crt -keyout conformance/selfsigned.key

openssl pkcs12 -export -in conformance/selfsigned.crt -out conformance/truststore.p12 -passout pass:changeit -jdktrust anyExtendedKeyUsage -name localhost
