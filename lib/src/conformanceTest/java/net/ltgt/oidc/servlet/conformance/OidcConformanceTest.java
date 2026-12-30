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
package net.ltgt.oidc.servlet.conformance;

import static com.google.common.base.MoreObjects.firstNonNull;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.TruthJUnit.assume;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.fail;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.oauth2.sdk.AccessTokenResponse;
import com.nimbusds.oauth2.sdk.GeneralException;
import com.nimbusds.oauth2.sdk.ParseException;
import com.nimbusds.oauth2.sdk.auth.TLSClientAuthentication;
import com.nimbusds.oauth2.sdk.http.HTTPRequest;
import com.nimbusds.oauth2.sdk.http.HTTPResponse;
import com.nimbusds.oauth2.sdk.token.DPoPTokenError;
import com.nimbusds.openid.connect.sdk.AuthenticationRequest;
import com.nimbusds.openid.connect.sdk.op.OIDCProviderMetadata;
import com.nimbusds.openid.connect.sdk.op.ReadOnlyOIDCProviderMetadata;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.ltgt.oidc.servlet.AuthenticationRedirector;
import net.ltgt.oidc.servlet.BackchannelLogoutServlet;
import net.ltgt.oidc.servlet.BackchannelLogoutSessionListener;
import net.ltgt.oidc.servlet.CallbackServlet;
import net.ltgt.oidc.servlet.Configuration;
import net.ltgt.oidc.servlet.DPoPNonceStore;
import net.ltgt.oidc.servlet.DPoPSupport;
import net.ltgt.oidc.servlet.InMemoryLoggedOutSessionStore;
import net.ltgt.oidc.servlet.JWTAuthorizationRequestHelper;
import net.ltgt.oidc.servlet.LoggedOutSessionStore;
import net.ltgt.oidc.servlet.LoginServlet;
import net.ltgt.oidc.servlet.LogoutCallbackServlet;
import net.ltgt.oidc.servlet.LogoutServlet;
import net.ltgt.oidc.servlet.OAuthTokensHandler;
import net.ltgt.oidc.servlet.PushedAuthorizationRequestHelper;
import net.ltgt.oidc.servlet.SingleDPoPNonceStore;
import net.ltgt.oidc.servlet.UserFilter;
import net.ltgt.oidc.servlet.Utils;
import net.ltgt.oidc.servlet.conformance.api.ClientAuthType;
import net.ltgt.oidc.servlet.conformance.api.Conformance;
import net.ltgt.oidc.servlet.conformance.api.RequestType;
import net.ltgt.oidc.servlet.conformance.api.ResponseMode;
import net.ltgt.oidc.servlet.conformance.api.SenderConstrain;
import net.ltgt.oidc.servlet.conformance.api.TestModule;
import net.ltgt.oidc.servlet.conformance.api.TestPlan;
import net.ltgt.oidc.servlet.conformance.api.TestState;
import org.eclipse.jetty.ee10.servlet.DefaultServlet;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.ClassTemplate;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ClassTemplateInvocationContext;
import org.junit.jupiter.api.extension.ClassTemplateInvocationContextProvider;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestInstancePostProcessor;
import org.junit.jupiter.params.AfterParameterizedClassInvocation;
import org.junit.jupiter.params.BeforeParameterizedClassInvocation;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

// TODO: refactor
// With some inspiration from https://github.com/panva/openid-client/blob/main/conformance/config.ts
@ParameterizedClass
@MethodSource("testPlans")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class OidcConformanceTest {
  // TODO: token
  private static final Conformance CONFORMANCE =
      new Conformance(System.getProperty("conformance.baseUrl"));

  static List<TestPlan> TEST_PLANS =
      List.of(
          // oidcc-client-basic-certification-test-plan
          TestPlan.clientBasicCertificationTestPlan(
              "oidcc-client-basic-certification-test-plan", RequestType.plain_http_request),
          TestPlan.clientBasicCertificationTestPlan(
              "oidcc-client-basic-certification-test-plan", RequestType.plain_http_request),
          // oidcc-client-formpost-basic-certification-test-plan
          TestPlan.clientBasicCertificationTestPlan(
              "oidcc-client-formpost-basic-certification-test-plan", RequestType.request_object),
          TestPlan.clientBasicCertificationTestPlan(
              "oidcc-client-formpost-basic-certification-test-plan", RequestType.request_object),
          // oidcc-client-test-plan
          TestPlan.clientTestPlan(
              "oidcc-client-test-plan",
              RequestType.plain_http_request,
              ClientAuthType.client_secret_basic,
              ResponseMode.default_),
          TestPlan.clientTestPlan(
              "oidcc-client-test-plan",
              RequestType.plain_http_request,
              ClientAuthType.client_secret_basic,
              ResponseMode.form_post),
          TestPlan.clientTestPlan(
              "oidcc-client-test-plan",
              RequestType.request_object,
              ClientAuthType.client_secret_basic,
              ResponseMode.default_),
          TestPlan.clientTestPlan(
              "oidcc-client-test-plan",
              RequestType.plain_http_request,
              ClientAuthType.client_secret_post,
              ResponseMode.default_),
          TestPlan.clientTestPlan(
              "oidcc-client-test-plan",
              RequestType.plain_http_request,
              ClientAuthType.client_secret_jwt,
              ResponseMode.default_),
          TestPlan.clientTestPlan(
              "oidcc-client-test-plan",
              RequestType.plain_http_request,
              ClientAuthType.private_key_jwt,
              ResponseMode.default_),
          TestPlan.clientTestPlan(
              "oidcc-client-test-plan",
              RequestType.plain_http_request,
              ClientAuthType.self_signed_tls_client_auth,
              ResponseMode.default_),
          // oidcc-client-config-certification-test-plan
          TestPlan.clientConfigCertificationTestPlan(
              RequestType.plain_http_request, //
              ClientAuthType.client_secret_basic,
              ResponseMode.default_),
          // oidcc-client-rp-initiated-logout-rp-basic
          TestPlan.clientRpInitiatedLogout(
              RequestType.plain_http_request, //
              ClientAuthType.client_secret_basic,
              ResponseMode.default_),
          // oidcc-client-back-channel-logout-rp-basic
          TestPlan.clientBackChannelLogout(
              RequestType.plain_http_request, //
              ClientAuthType.client_secret_basic,
              ResponseMode.default_),
          // oidcc-client-logout-test-plan
          TestPlan.clientLogout(
              RequestType.plain_http_request,
              ClientAuthType.client_secret_basic,
              ResponseMode.default_),
          // fapi2-security-profile-final-client-test-plan
          TestPlan.fapi2SecurityProfileClientTestPlan(
              ClientAuthType.private_key_jwt, SenderConstrain.dpop),
          TestPlan.fapi2SecurityProfileClientTestPlan(ClientAuthType.mtls, SenderConstrain.mtls),
          // fapi2-message-signing-final-client-test-plan
          TestPlan.fapi2MessageSigningClientTestPlan(
              ClientAuthType.private_key_jwt, SenderConstrain.dpop),
          TestPlan.fapi2MessageSigningClientTestPlan(ClientAuthType.mtls, SenderConstrain.mtls));

  static List<TestPlan> testPlans() throws Exception {
    var plan = System.getProperty("conformance.testPlan");
    if (plan != null) {
      return List.of(CONFORMANCE.parseTestPlan(plan));
    }
    return TEST_PLANS;
  }

  public static final String LOGIN_PATH = "/login";
  public static final String CALLBACK_PATH = "/callback";
  public static final String LOGOUT_PATH = "/logout";
  public static final String LOGOUT_CALLBACK_PATH = "/logout_callback";
  public static final String BACK_CHANNEL_LOGOUT_CALLBACK_PATH = "/backchannel-logout";

  @SuppressWarnings("NullAway")
  @Parameter
  TestPlan planConfig;

  @SuppressWarnings("NullAway")
  private Server server;

  @SuppressWarnings("NullAway")
  private ServerConnector connector;

  @SuppressWarnings("NullAway")
  private Conformance.PlanCreated plan;

  @BeforeParameterizedClassInvocation
  void setUp(TestPlan planConfig) throws Exception {
    server = new Server();
    connector = new ServerConnector(server);
    server.addConnector(connector);

    server.setDynamic(true);

    // Start the server so the connector reserves a port
    server.start();

    plan =
        CONFORMANCE.createPlan(
            planConfig,
            URI.create(getUrl(CALLBACK_PATH)),
            URI.create(getBackchannelUrl(BACK_CHANNEL_LOGOUT_CALLBACK_PATH)),
            URI.create(getUrl(LOGOUT_CALLBACK_PATH)));
  }

  @AfterParameterizedClassInvocation
  void tearDown() throws Exception {
    server.stop();
    CONFORMANCE.exportHtml(
        planConfig, plan.plan().id(), Files.createDirectories(Path.of("../conformance/reports/")));
  }

  String getUrl(String path) {
    return "http://app.localhost:%s%s".formatted(connector.getLocalPort(), path);
  }

  String getBackchannelUrl(String path) {
    return "http://host.docker.internal:%s%s".formatted(connector.getLocalPort(), path);
  }

  @Nested
  @ClassTemplate
  @ExtendWith({InvocationContextProvider.class, WebDriverExtension.class})
  class TestModuleTemplate {

    @SuppressWarnings("NullAway")
    TestModule testModule;

    private ServletContextHandler handler;
    private String testId;

    @BeforeEach
    void setUp() throws Exception {
      assume()
          .withMessage("Unsupported conformance module")
          .that(testModule.testModule())
          .isNoneOf(
              // Always use authorization header
              "oidcc-client-test-userinfo-bearer-body",
              // TODO: could be supported in a UserPrincipalFactory
              "oidcc-client-test-distributed-claims",
              // No support for WebFinger
              "oidcc-client-test-discovery-issuer-mismatch",
              "oidcc-client-test-discovery-webfinger-acct",
              "oidcc-client-test-discovery-webfinger-url",
              // Test fails when calling the user info endpoint
              "oidcc-client-test-discovery-jwks-uri-keys",
              // Test checks a supported algorithm
              "oidcc-client-test-rp-backchannel-rpinitlogout-wrong-alg",
              // No support for session management
              "oidcc-client-test-session-management",
              // No support for front-channel logout
              "oidcc-client-test-rp-frontchannel-rpinitlogout",
              "oidcc-client-test-rp-frontchannel-opinitlogout",
              // https://gitlab.com/openid/conformance-suite/-/work_items/2140
              "fapi2-security-profile-final-client-test-ensure-authorization-response-with-invalid-state-fails",
              "fapi2-security-profile-final-client-test-ensure-authorization-response-with-invalid-missing-state-fails");
      if (planConfig.client_auth_type() != ClientAuthType.client_secret_basic) {
        assume()
            .withMessage("Unsupported conformance module")
            .that(testModule.testModule())
            .isNotEqualTo("oidcc-client-test-client-secret-basic");
      }

      handler = new ServletContextHandler(ServletContextHandler.SESSIONS);

      testId =
          CONFORMANCE
              .createTest(plan.plan().id(), testModule.testModule(), testModule.variant())
              .id();

      CONFORMANCE.waitTest(testId, TestState.CONFIGURED, TestState.WAITING);

      var issuer = CONFORMANCE.getIssuer(testId);

      ReadOnlyOIDCProviderMetadata providerMetadata;
      try {
        providerMetadata = OIDCProviderMetadata.resolve(issuer);
      } catch (GeneralException e) {
        assertThat(testModule.testModule())
            .isEqualTo("fapi2-security-profile-final-client-test-discovery-issuer-mismatch");
        CONFORMANCE.waitTest(testId, TestState.FINISHED);
        CONFORMANCE.checkTestResult(testId);
        return;
      }
      if (planConfig.client_auth_type() == ClientAuthType.mtls
          || planConfig.client_auth_type() == ClientAuthType.self_signed_tls_client_auth) {
        providerMetadata = Utils.resolveMtlsEndpointAliases(providerMetadata);
      }

      DPoPSupport dpopSupport;
      DPoPNonceStore dpopNonceStore = new SingleDPoPNonceStore();
      if (planConfig.sender_constrain() == SenderConstrain.dpop) {
        dpopSupport = DPoPSupport.perSession(new ECKeyGenerator(Curve.P_256), JWSAlgorithm.ES256);
        handler.setAttribute(DPoPSupport.CONTEXT_ATTRIBUTE_NAME, dpopSupport);
        handler.setAttribute(DPoPNonceStore.CONTEXT_ATTRIBUTE_NAME, dpopNonceStore);
      } else {
        dpopSupport = null;
      }

      var configuration =
          new Configuration(
              providerMetadata,
              plan.clientId(),
              plan.getClientAuthenticationSupplier(URI.create(issuer.getValue())));
      handler.setAttribute(Configuration.CONTEXT_ATTRIBUTE_NAME, configuration);
      handler.setAttribute(
          AuthenticationRedirector.CONTEXT_ATTRIBUTE_NAME,
          // A null request_type is needed for FAPI2, that uses PAR
          switch (firstNonNull(planConfig.request_type(), RequestType.request_uri)) {
            case plain_http_request ->
                new AuthenticationRedirector(configuration, CALLBACK_PATH, dpopSupport);
            case request_object ->
                new AuthenticationRedirector(configuration, CALLBACK_PATH, dpopSupport) {
                  @Override
                  protected void sendRedirect(
                      AuthenticationRequest authenticationRequest, Consumer<URI> sendRedirect) {
                    JWTAuthorizationRequestHelper.UNSECURED.sendRedirect(
                        authenticationRequest, sendRedirect);
                  }
                };
            case request_uri ->
                new AuthenticationRedirector(configuration, CALLBACK_PATH, dpopSupport) {
                  private final PushedAuthorizationRequestHelper parHelper =
                      new PushedAuthorizationRequestHelper(configuration);

                  @Override
                  protected void sendRedirect(
                      AuthenticationRequest authenticationRequest, Consumer<URI> sendRedirect) {
                    parHelper.sendRedirect(authenticationRequest, sendRedirect);
                  }
                };
          });

      handler.addFilter(UserFilter.class, "/*", null);
      handler.addServlet(CallbackServlet.class, CALLBACK_PATH);
      handler.addServlet(LoginServlet.class, LOGIN_PATH);
      handler.addServlet(new LogoutServlet(LOGOUT_CALLBACK_PATH, true), LOGOUT_PATH);
      handler.addServlet(LogoutCallbackServlet.class, LOGOUT_CALLBACK_PATH);

      handler.addEventListener(new BackchannelLogoutSessionListener());
      handler.setAttribute(
          LoggedOutSessionStore.CONTEXT_ATTRIBUTE_NAME,
          new InMemoryLoggedOutSessionStore() {
            @Override
            protected void doLogout(Set<String> sessionIds) {
              for (var sessionId : sessionIds) {
                var session = handler.getSessionHandler().getManagedSession(sessionId);
                if (session != null) {
                  session.invalidate();
                }
              }
            }
          });
      handler.addServlet(BackchannelLogoutServlet.class, BACK_CHANNEL_LOGOUT_CALLBACK_PATH);

      // Jetty ClassLoaderResource works in such a way that for welcome files the directory must
      // only match in the same JAR or directory as the welcome file, so all resources here are
      // in a folder that will uniquely be in src/conformanceTest/resources.
      handler.setBaseResource(
          ResourceFactory.of(handler)
              .newClassLoaderResource("/net/ltgt/oidc/servlet/conformance/web-resources/"));
      handler.addServlet(DefaultServlet.class, "/");

      if (planConfig.planName().startsWith("fapi2-")) {
        handler.setAttribute(
            OAuthTokensHandler.CONTEXT_ATTRIBUTE_NAME,
            new OAuthTokensHandler() {
              @Override
              public void tokensAcquired(AccessTokenResponse tokenResponse, HttpSession session) {
                try {
                  var req =
                      new HTTPRequest(
                          HTTPRequest.Method.GET,
                          URI.create(CONFORMANCE.getExposed(testId, "accounts_endpoint")));
                  req.setAuthorization(
                      tokenResponse.getTokens().getAccessToken().toAuthorizationHeader());
                  HTTPResponse resp;
                  switch (planConfig.sender_constrain()) {
                    case SenderConstrain.mtls -> {
                      req.setSSLSocketFactory(
                          ((TLSClientAuthentication)
                                  configuration
                                      .getClientAuthenticationSupplier()
                                      .getClientAuthentication())
                              .getSSLSocketFactory());
                      resp = req.send();
                    }
                    case dpop -> {
                      req.setDPoP(
                          requireNonNull(dpopSupport)
                              .getProofFactory(session)
                              .createDPoPJWT(
                                  req.getMethod().toString(),
                                  req.getURI(),
                                  tokenResponse.getTokens().getAccessToken(),
                                  dpopNonceStore.getNonce(req.getURI())));
                      resp = req.send();
                      if (resp.getStatusCode() == 401
                          && DPoPTokenError.USE_DPOP_NONCE.equals(
                              DPoPTokenError.parse(resp.getWWWAuthenticate()))) {
                        var nonce = resp.getDPoPNonce();
                        dpopNonceStore.setNonce(req.getURI(), nonce);
                        req.setDPoP(
                            requireNonNull(dpopSupport)
                                .getProofFactory(session)
                                .createDPoPJWT(
                                    req.getMethod().toString(),
                                    req.getURI(),
                                    tokenResponse.getTokens().getAccessToken(),
                                    nonce));
                        resp = req.send();
                      }
                    }
                    case null -> resp = req.send();
                  }
                  assertThat(resp.getStatusCode()).isEqualTo(200);
                } catch (IOException | JOSEException | ParseException e) {
                  fail(e);
                }
              }
            });
      }

      server.setHandler(handler);
      handler.start();
    }

    @AfterEach
    void tearDown() throws Exception {
      if (handler != null) {
        handler.stop();
      }
      server.setHandler((Handler) null);
    }

    @Test
    void test(WebDriver driver) throws Exception {
      if (testModule
          .testModule()
          .equals("fapi2-security-profile-final-client-test-discovery-issuer-mismatch")) {
        // Already handled in setup above
        return;
      }
      if (testModule.testModule().equals("oidcc-client-test-discovery-openid-config")) {
        CONFORMANCE.waitTest(testId, TestState.FINISHED);
        CONFORMANCE.checkTestResult(testId);
        return;
      }
      CONFORMANCE.waitTest(testId, TestState.WAITING);
      driver.get(getUrl("/"));
      driver.findElement(By.linkText("Login")).click();

      switch (testModule.testModule()) {
        case "oidcc-client-test-signing-key-rotation" -> {
          CONFORMANCE.waitTest(testId, TestState.WAITING);
          driver.manage().deleteAllCookies();
          driver.get(getUrl("/"));
          driver.findElement(By.linkText("Login")).click();
        }
        default -> {
          if (testModule.testModule().startsWith("oidcc-client-test-rp-backchannel-rpinitlogout")
              || testModule.testModule().startsWith("oidcc-client-test-rp-init-logout")) {
            CONFORMANCE.waitTest(testId, TestState.WAITING);
            driver.findElement(By.id("logout")).click();
          }
        }
      }
      CONFORMANCE.waitTest(testId, TestState.FINISHED);
      CONFORMANCE.checkTestResult(testId);
    }
  }

  static class InvocationContextProvider implements ClassTemplateInvocationContextProvider {
    @Override
    public boolean supportsClassTemplate(ExtensionContext context) {
      return true;
    }

    @Override
    public Stream<? extends ClassTemplateInvocationContext> provideClassTemplateInvocationContexts(
        ExtensionContext context) {
      return ((OidcConformanceTest)
              context.getParent().get().getParent().get().getRequiredTestInstance())
          .plan.plan().modules().stream().map(this::createInvocationContext);
    }

    private ClassTemplateInvocationContext createInvocationContext(TestModule testModule) {
      return new ClassTemplateInvocationContext() {
        @Override
        public String getDisplayName(int invocationIndex) {
          return testModule.testModule();
        }

        @Override
        public List<Extension> getAdditionalExtensions() {
          return List.of(
              (TestInstancePostProcessor)
                  (testInstance, context) ->
                      ((TestModuleTemplate) testInstance).testModule = testModule);
        }
      };
    }

    @Override
    public boolean mayReturnZeroClassTemplateInvocationContexts(ExtensionContext context) {
      return true;
    }
  }
}
