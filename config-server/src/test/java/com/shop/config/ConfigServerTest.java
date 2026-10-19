package com.shop.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;

// Starts the Config Server on the real config-repo/ folder and asks for catalog's settings, like catalog does at
// startup. The path differs from application.properties because Maven runs the tests in the module folder
@SpringBootTest(properties = "spring.cloud.config.server.native.search-locations=file:../config-repo")
@AutoConfigureMockMvc
class ConfigServerTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void servesCatalogsSettingsFromTheConfigRepo() {
        assertThat(mvc.get().uri("/catalog-service/default"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.propertySources[0].source['spring.datasource.url']")
                .isEqualTo("jdbc:postgresql://localhost:5433/catalog");
    }

    // A name without a file is not an error: the server answers with no settings at all
    @Test
    void unknownServiceGetsNoSettings() {
        assertThat(mvc.get().uri("/no-such-service/default"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.propertySources").asArray().isEmpty();
    }
}
