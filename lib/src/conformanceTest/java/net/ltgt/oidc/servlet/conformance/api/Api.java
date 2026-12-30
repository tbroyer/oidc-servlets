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

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;
import retrofit2.http.Streaming;

interface Api {
  @POST("/api/plan")
  Call<PlanCreatedResponse> createPlan(
      @Query("planName") String planName,
      @Query("variant") String variant,
      @Body TestConfiguration config);

  @GET("/api/plan/exporthtml/{id}")
  @Streaming
  Call<ResponseBody> exportHtml(@Path("id") String planId);

  @POST("/api/runner")
  Call<TestCreatedResponse> createTest(
      @Query("plan") String planId, @Query("test") String testId, @Query("variant") String variant);

  @GET("/api/runner/{test}")
  Call<TestStatusResponse> getTestStatus(@Path("test") String testId);

  @GET("/api/runner/{test}/wait-state")
  Call<WaitState> waitTest(@Path("test") String testId, @Query("states") String states);

  @GET("/api/info/{test}")
  Call<TestInfoResponse> getTestInfo(@Path("test") String testId);
}
