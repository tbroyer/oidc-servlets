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

import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record TestPlan(
    String planName,
    boolean needsClientRegistration,
    @Nullable RequestType request_type,
    @Nullable ClientAuthType client_auth_type,
    @Nullable ResponseMode response_mode,
    boolean needsResponseType,
    @Nullable String fapi_profile,
    @Nullable String fapi_response_mode,
    @Nullable SenderConstrain sender_constrain,
    @Nullable RequestMethod fapi_auth_request_method,
    @Nullable String fapi_client_type,
    @Nullable String fapi_request_method) {

  @Override
  public ClientAuthType client_auth_type() {
    return client_auth_type == null ? ClientAuthType.client_secret_basic : client_auth_type;
  }

  public Map<String, String> toVariantMap() {
    Map<String, String> map = new LinkedHashMap<>();
    if (needsClientRegistration) {
      map.put("client_registration", "static_client");
    }
    if (request_type != null) {
      map.put("request_type", request_type.name());
    }
    if (client_auth_type != null) {
      map.put("client_auth_type", client_auth_type.name());
    }
    if (response_mode != null) {
      map.put(
          "response_mode",
          response_mode == ResponseMode.default_ ? "default" : response_mode.name());
    }
    if (needsResponseType) {
      map.put("response_type", "code");
    }
    if (fapi_profile != null) {
      map.put("fapi_profile", fapi_profile);
    }
    if (fapi_response_mode != null) {
      map.put("fapi_response_mode", fapi_response_mode);
    }
    if (sender_constrain != null) {
      map.put("sender_constrain", sender_constrain.name());
    }
    if (fapi_auth_request_method != null) {
      map.put("fapi_auth_request_method", fapi_auth_request_method.name());
    }
    if (fapi_client_type != null) {
      map.put("fapi_client_type", fapi_client_type);
    }
    if (fapi_request_method != null) {
      map.put("fapi_request_method", fapi_request_method);
    }
    return map;
  }

  public static TestPlan clientBasicCertificationTestPlan(
      String planName, //
      RequestType request_type) {
    return new TestPlan(
        planName, true, request_type, null, null, false, null, null, null, null, null, null);
  }

  public static TestPlan clientTestPlan(
      String planName,
      RequestType request_type,
      ClientAuthType client_auth_type,
      ResponseMode response_mode) {
    return new TestPlan(
        planName,
        true,
        request_type,
        client_auth_type,
        response_mode,
        true,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public static TestPlan clientConfigCertificationTestPlan(
      RequestType request_type, ClientAuthType client_auth_type, ResponseMode response_mode) {
    return new TestPlan(
        "oidcc-client-config-certification-test-plan",
        true,
        request_type,
        client_auth_type,
        response_mode,
        false,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public static TestPlan clientRpInitiatedLogout(
      RequestType request_type, ClientAuthType client_auth_type, ResponseMode response_mode) {
    return new TestPlan(
        "oidcc-client-rp-initiated-logout-rp-basic",
        true,
        request_type,
        client_auth_type,
        response_mode,
        false,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public static TestPlan clientBackChannelLogout(
      RequestType request_type, ClientAuthType client_auth_type, ResponseMode response_mode) {
    return new TestPlan(
        "oidcc-client-back-channel-logout-rp-basic",
        true,
        request_type,
        client_auth_type,
        response_mode,
        false,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public static TestPlan clientLogout(
      RequestType request_type, ClientAuthType client_auth_type, ResponseMode response_mode) {
    return new TestPlan(
        "oidcc-client-logout-test-plan",
        true,
        request_type,
        client_auth_type,
        response_mode,
        true,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public static TestPlan fapi2SecurityProfileClientTestPlan(
      ClientAuthType client_auth_type, SenderConstrain sender_constrain) {
    return new TestPlan(
        "fapi2-security-profile-final-client-test-plan",
        false,
        null,
        client_auth_type,
        null,
        false,
        "plain_fapi",
        null,
        sender_constrain,
        null,
        "oidc",
        null);
  }

  public static TestPlan fapi2MessageSigningClientTestPlan(
      ClientAuthType client_auth_type, SenderConstrain sender_constrain) {
    return new TestPlan(
        "fapi2-message-signing-final-client-test-plan",
        false,
        null,
        client_auth_type,
        null,
        false,
        "plain_fapi",
        "plain_response",
        sender_constrain,
        null,
        "oidc",
        "unsigned");
  }
}
