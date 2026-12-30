plugins {
    id("local.java-conventions")
    id("local.maven-publish-conventions")
    `java-library`
    `java-test-fixtures`
    alias(libs.plugins.testRetry)
}

dependencies {
    api(platform(projects.oidcServletsBom))

    api(libs.jspecify)
    api(libs.errorprone.annotations)
    api(libs.nimbus.oidcSdk)
    api(libs.nimbus.joseJwt)
    api(libs.jakarta.servletApi)

    testFixturesApi(libs.junitJupiter.api)
    testFixturesApi(platform(libs.jetty.bom))
    testFixturesApi(platform(libs.jetty.ee10.bom))
    testFixturesApi(libs.jetty.servlet)
    testFixturesRuntimeOnly(libs.jetty.slf4jImpl)
    testFixturesApi(libs.selenium)
    testFixturesImplementation(libs.truth)
}

testing {
    suites {
        withType<JvmTestSuite>().configureEach {
            useJUnitJupiter(libs.versions.junitJupiter)
        }
        named<JvmTestSuite>("test") {
            dependencies {
                implementation(libs.truth)
                implementation(libs.guava.testlib)
            }
        }
        register<JvmTestSuite>("functionalTest") {
            dependencies {
                implementation(project())
                implementation(testFixtures(project()))
                implementation(libs.truth)
            }
            targets.configureEach {
                testTask {
                    systemProperty("test.port", 8000)
                    systemProperty("test.issuer", "http://auth.localhost:8080/realms/example")
                    systemProperty("test.clientId", "app")
                    systemProperty("test.clientSecret", "this_secret_must_be_32_byte_long")

                    retry {
                        maxRetries = 2
                    }
                }
            }
        }
        register<JvmTestSuite>("conformanceTest") {
            dependencies {
                implementation(project())
                implementation(libs.bouncycastle.pkix)
                implementation(platform(libs.jetty.bom))
                implementation(platform(libs.jetty.ee10.bom))
                implementation(libs.jetty.servlet)
                implementation(libs.okhttp)
                implementation(libs.retrofit)
                implementation(libs.retrofit.moshi)
                implementation(libs.moshi)
                runtimeOnly(libs.jetty.slf4jImpl)
                implementation(libs.selenium)
                implementation(libs.truth)
            }
            targets.configureEach {
                testTask {
                    systemProperty(
                        "javax.net.ssl.trustStore",
                        isolated.rootProject.projectDirectory
                            .file("conformance/truststore.p12")
                            .asFile.path,
                    )
                    systemProperty("javax.net.ssl.trustStorePassword", "changeit")
                    systemProperty("javax.net.ssl.trustStoreType", "pkcs12")

                    systemProperty(
                        "conformance.baseUrl",
                        providers.gradleProperty("conformance.baseUrl").getOrElse("https://conformance.localhost:8443/"),
                    )
                    systemProperty(
                        "conformance.mtlsBaseUrl",
                        providers.gradleProperty("conformance.mtlsBaseUrl").getOrElse("https://conformance.localhost:8444/"),
                    )
                    providers.gradleProperty("conformance.apiToken").orNull?.also {
                        systemProperty("conformance.apiToken", it)
                    }
                    providers.gradleProperty("conformance.testPlan").orNull?.also {
                        systemProperty("conformance.testPlan", it)
                    }
                }
            }
        }
    }
}

tasks {
    javadoc {
        title = "OIDC Servlets API"
    }
}

mavenPublishing {
    pom {
        name = "OIDC Servlets"
        description = "Servlets implementing OpenID Connect, through the Nimbus SDK"
    }
}

// Don't publish test fixtures
// https://docs.gradle.org/current/userguide/java_testing.html#ex-disable-publishing-of-test-fixtures-variants
val javaComponent = components["java"] as AdhocComponentWithVariants
javaComponent.withVariantsFromConfiguration(configurations.testFixturesApiElements.get()) { skip() }
javaComponent.withVariantsFromConfiguration(configurations.testFixturesRuntimeElements.get()) { skip() }
// Workaround for https://github.com/vanniktech/gradle-maven-publish-plugin/issues/779
mavenPublishing.configureBasedOnAppliedPlugins()
javaComponent.withVariantsFromConfiguration(configurations["testFixturesSourcesElements"]) { skip() }
