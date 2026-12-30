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
package net.ltgt.oidc.servlet;

import static com.nimbusds.openid.connect.sdk.OIDCScopeValue.OPENID;
import static java.util.Objects.requireNonNull;

import com.google.errorprone.annotations.ForOverride;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.factories.DefaultJWSSignerFactory;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jwt.JWT;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.oauth2.sdk.Scope;
import com.nimbusds.openid.connect.sdk.AuthenticationRequest;
import java.net.URI;
import java.security.Provider;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Helps implement JWT-secured authorization requests.
 *
 * <p>Override {@link AuthenticationRedirector#sendRedirect(AuthenticationRequest, Consumer)} to
 * call {@link #sendRedirect(AuthenticationRequest, Consumer)} to secure the authentication request
 * in a JWT.
 *
 * {@snippet lang=java :
 * servletContext.setAttribute(
 *     AuthenticationRedirector.CONTEXT_ATTRIBUTE_NAME,
 *     new AuthenticationRedirector(configuration, callbackPath) {
 *       private final JWTAuthorizationRequestHelper jarHelper = JWTAuthorizationRequestHelper.create(jwk, jwsAlg);
 *
 *       @Override
 *       public void sendRedirect(AuthenticationRequest authenticationRequest, Consumer<URI> sendRedirect) {
 *         jarHelper.sendRedirect(authenticationRequest, sendRedirect);
 *       }
 *     });
 * }
 *
 * @see #UNSECURED to use unsecured (unsigned, unencrypted) JWT, as permitted by OpenID Connect
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9101">The OAuth 2.0 Authorization
 *     Framework: JWT-Secured Authorization Request (JAR)</a>
 */
public abstract class JWTAuthorizationRequestHelper {

  /**
   * A special {@link JWTAuthorizationRequestHelper} instance to support unsecured JWT request
   * objects, as allowed by OpenID Connect (but not by RFC 9101).
   *
   * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#JWTRequests">OpenID Connect
   *     Core: Passing Request Parameters as JWTs</a>
   */
  public static final JWTAuthorizationRequestHelper UNSECURED =
      new JWTAuthorizationRequestHelper() {
        @Override
        JWT createRequestObject(JWTClaimsSet claimsSet) throws JOSEException {
          return new PlainJWT(claimsSet);
        }

        @Override
        protected SignedJWT sign(JWTClaimsSet claimsSet) throws JOSEException {
          throw new UnsupportedOperationException();
        }
      };

  public static final JOSEObjectType TYPE = new JOSEObjectType("oauth-authz-req+jwt");

  /**
   * Creates a helper to sign the JWT with the given key and algorithm.
   *
   * <p>This is equivalent to {@code new JWTAuthorizationRequestHelper(jwk, jwsAlg, null)}.
   */
  public static JWTAuthorizationRequestHelper create(JWK jwk, JWSAlgorithm jwsAlg)
      throws JOSEException {
    return create(jwk, jwsAlg, null);
  }

  /** Creates a helper to sign the JWT with the given key, algorithm and JCA provider. */
  public static JWTAuthorizationRequestHelper create(
      JWK jwk, JWSAlgorithm jwsAlg, @Nullable Provider jcaProvider) throws JOSEException {
    var factory = new DefaultJWSSignerFactory();
    if (jcaProvider != null) {
      factory.getJCAContext().setProvider(jcaProvider);
    }
    var jwsSigner = factory.createJWSSigner(requireNonNull(jwk), requireNonNull(jwsAlg));

    return new JWTAuthorizationRequestHelper() {
      @Override
      protected SignedJWT sign(JWTClaimsSet claimsSet) throws JOSEException {
        var jar =
            new SignedJWT(
                new JWSHeader.Builder(jwsAlg).type(TYPE).keyID(jwk.getKeyID()).build(), claimsSet);
        jar.sign(jwsSigner);
        return jar;
      }
    };
  }

  public void sendRedirect(
      AuthenticationRequest authenticationRequest, Consumer<URI> sendRedirect) {
    try {
      sendRedirect.accept(
          new AuthenticationRequest.Builder(
                  createRequestObject(authenticationRequest.toJWTClaimsSet()),
                  authenticationRequest.getClientID())
              .endpointURI(authenticationRequest.getEndpointURI())
              // OpenID Connect requires the scope and response type
              .scope(new Scope(OPENID))
              .responseType(authenticationRequest.getResponseType())
              .build()
              .toURI());
    } catch (JOSEException e) {
      throw new RuntimeException(e);
    }
  }

  /**
   * Only there to allow the {@link #UNSECURED} implementation.
   *
   * <p>This is a bit of a wart as {@code UNSECURED} was retrofitted to support the OpenID-specific
   * case of unsigned JARs.
   */
  @ForOverride
  JWT createRequestObject(JWTClaimsSet claimsSet) throws JOSEException {
    return maybeEncrypt(sign(claimsSet));
  }

  /** Signs the given JWT claims set to create the request's JWT. */
  protected abstract SignedJWT sign(JWTClaimsSet claimsSet) throws JOSEException;

  /**
   * Possibly encrypts the signed JWT into a nested JWT.
   *
   * @implSpec The default implementation returns the signed JWT as-is, without additionally
   *     encrypting it.
   */
  @ForOverride
  protected JWT maybeEncrypt(SignedJWT signed) throws JOSEException {
    return signed;
  }
}
