/*
 * Copyright © 2026 Thomas Broyer
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package net.ltgt.oidc.servlet.conformance.api;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.TruthJUnit.assume;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.util.Base64;
import com.nimbusds.jose.util.X509CertUtils;
import com.nimbusds.jwt.util.DateUtils;
import com.nimbusds.oauth2.sdk.Scope;
import com.nimbusds.oauth2.sdk.assertions.jwt.JWTAssertionFactory;
import com.nimbusds.oauth2.sdk.auth.ClientSecretBasic;
import com.nimbusds.oauth2.sdk.auth.ClientSecretJWT;
import com.nimbusds.oauth2.sdk.auth.ClientSecretPost;
import com.nimbusds.oauth2.sdk.auth.JWTAuthenticationClaimsSet;
import com.nimbusds.oauth2.sdk.auth.PrivateKeyJWT;
import com.nimbusds.oauth2.sdk.auth.Secret;
import com.nimbusds.oauth2.sdk.auth.SelfSignedTLSClientAuthentication;
import com.nimbusds.oauth2.sdk.client.ClientInformation;
import com.nimbusds.oauth2.sdk.id.Audience;
import com.nimbusds.oauth2.sdk.id.ClientID;
import com.nimbusds.oauth2.sdk.id.Identifier;
import com.nimbusds.oauth2.sdk.id.Issuer;
import com.nimbusds.oauth2.sdk.id.JWTID;
import com.nimbusds.oauth2.sdk.util.X509CertificateUtils;
import com.nimbusds.openid.connect.sdk.OIDCScopeValue;
import com.nimbusds.openid.connect.sdk.rp.OIDCClientMetadata;
import com.squareup.moshi.JsonAdapter;
import com.squareup.moshi.JsonReader;
import com.squareup.moshi.JsonWriter;
import com.squareup.moshi.Moshi;
import com.squareup.moshi.Types;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Type;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import net.ltgt.oidc.servlet.ClientAuthenticationSupplier;
import org.bouncycastle.operator.OperatorCreationException;
import org.jspecify.annotations.Nullable;
import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.moshi.MoshiConverterFactory;

public class Conformance {
  private static final Type MAP_STRING_STRING =
      Types.newParameterizedType(Map.class, String.class, String.class);

  private final Moshi moshi;
  private final Api api;

  public Conformance(String baseUrl) {
    moshi =
        new Moshi.Builder()
            // Parse/serialize Nimbus Identifier values
            .add((type, annotations, moshi) -> {
              var rawType = Types.getRawType(type);
              if (!Identifier.class.isAssignableFrom(rawType)) {
                return null;
              }
              var identifierType = rawType.asSubclass(Identifier.class);
              MethodHandle parse;
              try {
                parse =
                    MethodHandles.publicLookup()
                        .findStatic(
                            identifierType,
                            "parse",
                            MethodType.methodType(identifierType, String.class));
              } catch (NoSuchMethodException | IllegalAccessException e) {
                throw new RuntimeException(e);
              }
              return new JsonAdapter<Identifier>() {
                @Override
                public Identifier fromJson(JsonReader reader) throws IOException {
                  try {
                    return identifierType.cast(parse.invokeWithArguments(reader.nextString()));
                  } catch (Throwable e) {
                    throw new RuntimeException(e);
                  }
                }

                @Override
                public void toJson(JsonWriter writer, @Nullable Identifier value)
                    throws IOException {
                  writer.value(value == null ? null : value.getValue());
                }
              };
            })
            .build();
    // TODO: token
    api =
        new Retrofit.Builder()
            .baseUrl(baseUrl)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(Api.class);
  }

  public TestPlan parseTestPlan(String plan) throws IOException {
    return requireNonNull(moshi.adapter(TestPlan.class).fromJson(plan));
  }

  public record PlanCreated(
      PlanCreatedResponse plan,
      ClientID clientId,
      Function<URI, ClientAuthenticationSupplier> clientAuthenticationSupplierFactory) {
    public ClientAuthenticationSupplier getClientAuthenticationSupplier(URI audience) {
      return clientAuthenticationSupplierFactory.apply(audience);
    }
  }

  public PlanCreated createPlan(
      TestPlan plan, URI redirectUri, URI backchannelLogoutCallbackUri, URI postLogoutRedirectUri)
      throws JOSEException, IOException, OperatorCreationException, GeneralSecurityException {
    var clientId = new ClientID();
    Secret clientSecret;
    Function<URI, ClientAuthenticationSupplier> clientAuthenticationSupplierFactory;
    var clientMetadata = new OIDCClientMetadata();
    clientMetadata.setRedirectionURI(redirectUri);
    clientMetadata.setCustomField("redirect_uri", redirectUri.toString());
    clientMetadata.setPostLogoutRedirectionURIs(Set.of(postLogoutRedirectUri));
    clientMetadata.setBackChannelLogoutURI(backchannelLogoutCallbackUri);
    clientMetadata.requiresBackChannelLogoutSession(true);
    // Same value as in AuthenticationRedirector
    clientMetadata.setScope(
        new Scope(OIDCScopeValue.OPENID, OIDCScopeValue.PROFILE, OIDCScopeValue.EMAIL));
    switch (plan.client_auth_type()) {
      case client_secret_basic -> {
        clientSecret = new Secret();
        clientAuthenticationSupplierFactory =
            ignored -> () -> new ClientSecretBasic(clientId, clientSecret);
      }
      case client_secret_post -> {
        clientSecret = new Secret();
        clientAuthenticationSupplierFactory =
            ignored -> () -> new ClientSecretPost(clientId, clientSecret);
      }
      case client_secret_jwt -> {
        clientSecret = new Secret();
        clientAuthenticationSupplierFactory =
            audience ->
                () -> {
                  try {
                    // https://gitlab.com/openid/conformance-suite/-/work_items/2129
                    // return new ClientSecretJWT(
                    //     clientId, audience, JWSAlgorithm.HS256, clientSecret);
                    @SuppressWarnings("JavaUtilDate")
                    var exp = new Date(new Date().getTime() + 60_000L);
                    @SuppressWarnings("JavaUtilDate")
                    var iat = new Date();
                    return new ClientSecretJWT(
                        JWTAssertionFactory.create(
                            new JWTAuthenticationClaimsSet(
                                new ClientID(clientId),
                                new Audience(audience).toSingleAudienceList(),
                                exp,
                                null,
                                iat,
                                new JWTID()),
                            JWSAlgorithm.HS256,
                            clientSecret));
                  } catch (JOSEException e) {
                    throw new RuntimeException(e);
                  }
                };
      }
      case private_key_jwt -> {
        clientSecret = null;
        var jwk =
            new ECKeyGenerator(Curve.P_256)
                .keyIDFromThumbprint(true)
                .algorithm(JWSAlgorithm.ES256)
                .generate();
        clientAuthenticationSupplierFactory =
            audience ->
                () -> {
                  try {
                    // https://gitlab.com/openid/conformance-suite/-/work_items/2129
                    // return new PrivateKeyJWT(
                    //     clientId,
                    //     audience,
                    //     (JWSAlgorithm) jwk.getAlgorithm(),
                    //     jwk.toPrivateKey(),
                    //     jwk.getKeyID(),
                    //     null);
                    @SuppressWarnings("JavaUtilDate")
                    var exp = new Date(new Date().getTime() + 60_000L);
                    @SuppressWarnings("JavaUtilDate")
                    var iat = new Date();
                    return new PrivateKeyJWT(
                        new JWTAuthenticationClaimsSet(
                            clientId,
                            new Audience(audience).toSingleAudienceList(),
                            exp,
                            null,
                            iat,
                            new JWTID()),
                        (JWSAlgorithm) jwk.getAlgorithm(),
                        jwk.toPrivateKey(),
                        jwk.getKeyID(),
                        null,
                        null,
                        null);
                  } catch (JOSEException e) {
                    throw new RuntimeException(e);
                  }
                };
        clientMetadata.setJWKSet(new JWKSet(jwk.toPublicJWK()));
      }
      case self_signed_tls_client_auth, mtls -> {
        clientSecret = null;
        var jwk =
            new ECKeyGenerator(Curve.P_256)
                .algorithm(JWSAlgorithm.ES256)
                //            new RSAKeyGenerator(2048)
                //                .keyIDFromThumbprint(true)
                .keyIDFromThumbprint(true)
                .generate();
        // https://connect2id.com/products/nimbus-oauth-openid-connect-sdk/examples/utils/self-signed-client-cert
        // https://connect2id.com/products/nimbus-oauth-openid-connect-sdk/examples/utils/custom-key-store
        @SuppressWarnings("JavaUtilDate")
        var now = new Date();
        @SuppressWarnings("JavaUtilDate")
        var exp = DateUtils.fromSecondsSinceEpoch(DateUtils.toSecondsSinceEpoch(now) + 3600);
        var cert =
            X509CertificateUtils.generateSelfSigned(
                new Issuer(clientId), now, exp, jwk.toPublicKey(), jwk.toPrivateKey());
        // OIDC Conformance requires x5c
        jwk =
            new ECKey.Builder(jwk) //
                .x509CertChain(List.of(Base64.encode(cert.getEncoded())))
                .build();

        var ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null);
        X509CertUtils.store(ks, jwk.toPrivateKey(), new char[0], cert);

        var kmf = KeyManagerFactory.getInstance("SunX509");
        kmf.init(ks, new char[0]);

        var tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init((KeyStore) null);

        var sslContext = SSLContext.getInstance("TLS");
        sslContext.init(kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());

        var clientAuthentication =
            new SelfSignedTLSClientAuthentication(clientId, sslContext.getSocketFactory());
        clientAuthenticationSupplierFactory = ignored -> () -> clientAuthentication;
        clientMetadata.setJWKSet(new JWKSet(jwk.toPublicJWK()));
        clientMetadata.setCustomField("certificate", X509CertUtils.toPEMString(cert));
      }
      default -> throw new IllegalArgumentException(plan.client_auth_type().name());
    }
    ClientInformation clientInfo =
        new ClientInformation(clientId, null, clientMetadata, clientSecret);
    return new PlanCreated(
        createPlan(plan.planName(), plan.toVariantMap(), clientInfo.toJSONObject()),
        clientId,
        clientAuthenticationSupplierFactory);
  }

  private PlanCreatedResponse createPlan(
      String planName, Map<String, String> variant, Map<String, ?> client) throws IOException {
    String alias = UUID.randomUUID().toString();
    return exec(
        api.createPlan(
            planName,
            moshi.adapter(MAP_STRING_STRING).toJson(variant),
            new TestConfiguration(alias, client)));
  }

  public TestCreatedResponse createTest(String planId, String testId, Map<String, String> variant)
      throws IOException {
    return exec(api.createTest(planId, testId, moshi.adapter(MAP_STRING_STRING).toJson(variant)));
  }

  @CanIgnoreReturnValue
  public TestState waitTest(String testId, TestState... states) throws IOException {
    return waitTest(testId, Set.of(states), 3);
  }

  private TestState waitTest(String testId, Set<TestState> states, int retries) throws IOException {
    try {
      var waitState =
          exec(
              api.waitTest(
                  testId,
                  Stream.concat(Stream.of(TestState.INTERRUPTED), states.stream())
                      .distinct()
                      .map(TestState::name)
                      .collect(Collectors.joining(","))));
      // TODO: handle timeout response (should never happen: longer than OkHttp's timeouts)
      assertThat(waitState.state()).isNotNull();
      if (!states.contains(TestState.INTERRUPTED)) {
        assertThat(waitState.state()).isNotEqualTo(TestState.INTERRUPTED);
      }
      return requireNonNull(waitState.state());
    } catch (SocketTimeoutException ste) {
      // retry
      if (retries > 0) {
        return waitTest(testId, states, retries - 1);
      }
      throw ste;
    }
  }

  public Issuer getIssuer(String testId) throws IOException {
    return new Issuer(getExposed(testId, "issuer"));
  }

  public String getExposed(String testId, String key) throws IOException {
    return requireNonNull(exec(api.getTestStatus(testId)).exposed().get(key));
  }

  public void checkTestResult(String testId) throws IOException {
    var testInfo = exec(api.getTestInfo(testId));
    assertThat(testInfo.result()).isAnyOf(TestResult.PASSED, TestResult.SKIPPED);
    assume().that(testInfo.result()).isEqualTo(TestResult.PASSED);
  }

  public void exportHtml(TestPlan plan, String planId, Path targetDir) throws IOException {
    try (var body = exec(api.exportHtml(planId))) {
      Files.copy(
          body.byteStream(),
          targetDir.resolve(
              "%s-%s-%s.zip"
                  .formatted(
                      plan.planName(), String.join("-", plan.toVariantMap().values()), planId)));
    }
  }

  private <T> T exec(Call<T> call) throws IOException {
    var response = call.execute();
    if (!response.isSuccessful()) {
      fail(requireNonNull(response.errorBody()).string());
    }
    return requireNonNull(response.body());
  }
}
