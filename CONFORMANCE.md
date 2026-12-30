# Conformance Testing

The library is tested against the [OpenID Conformance Suite](https://gitlab.com/openid/conformance-suite) for the following profiles:

* OpenID Connect Core
  * Basic Certification Profile Relying Party Tests
  * Form Post Basic Certification Profile Relying Party Tests
  * Configuration Certification Profile Relying Party Tests
  * Comprehensive client test (not part of certification program)
* OpenID Connect Logout
  * RP Initiated Logout RP Certification Profile Relying Party Tests (Basic)
  * Back Channel Logout RP Certification Profile Relying Party Tests (Basic)
  * Comprehensive relying party logout test (not part of certification program)
* FAPI2
  * FAPI2-Security-Profile-Final: Relying Party (client) test
  * FAPI2-Message-Signing-Final: Relying Party (client) test

All client authentication types are tested (depending on the profile):

* client_secret_basic
* client_secret_post
* client_secret_jwt
* private_key_jwt
* self_signed_tls_client_auth

All sender constrained access token modes are tested (depending on the profile):

* mtls
* dpop

All response modes are tested (depending on the profile):

* query
* form_post

All request types are tested (depending on the profile):

* plain HTTP request
* unsigned-JWT request object
* pushed authorization request

To run the conformance tests, you first need a conformance suite server. You can run one locally if needed.

## Running the Conformance Suite Server locally

First, if you don't have a reverse proxy (could also be a pgrok or ngrok tunnel), you'll have to generate self-signed certificates for the HTTPS and a corresponding truststore for the test JVM:

```sh
conformance/generate-selfsigned.sh
```

If you have your own reverse proxy, point it to port 8443, and define its URL in the `BASE_URL` environment variable.
Note that you won't be able to run mTLS conformance tests then, unless you configure another endpoint for mTLS (have a look at the OpenID Conformance Suite's Nginx configuration), and then define its URL in the `MTLS_BASE_URL` environment variable.

Then you can run the server using Docker Compose:

```sh
docker compose -f conformance/compose.yaml up -d
```

## Running the Conformance Tests

Once you have a conformance suite server running, you can run the conformance tests:

```sh
./gradlew conformanceTest "-Pconformance.baseUrl=$BASE_URL" "-Pconformance.mtlsBaseUrl=$MTLS_BASE_URL"
```

If you're running the conformance suite server locally with the provided reverse proxy and generated certificates, then don't passe the `-Pconformance.…` arguments.
