package com.shop.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;

// Starts the Config Server on the real config-repo/ folder and asks for settings like a service does at startup.
// The path differs from application.properties because Maven runs the tests in the module folder
@SpringBootTest(properties = "spring.cloud.config.server.native.search-locations=file:../config-repo")
@AutoConfigureMockMvc
class ConfigServerTest {

    @Autowired
    MockMvcTester mvc;

    // The most specific file comes first, and the first one that sets a key wins
    @Test
    void catalogWithTheDevProfileGetsFourFilesMostSpecificFirst() {
        assertThat(mvc.get().uri("/catalog-service/dev"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.propertySources[*].name").asArray().containsExactly(
                        "file:../config-repo/catalog-service-dev.properties",
                        "file:../config-repo/application-dev.properties",
                        "file:../config-repo/catalog-service.properties",
                        "file:../config-repo/application.properties");
    }

    @Test
    void theDevProfileHasTheDatabaseAddress() {
        assertThat(mvc.get().uri("/catalog-service/dev"))
                .bodyJson()
                .extractingPath("$.propertySources[0].source['spring.datasource.url']")
                .isEqualTo("jdbc:postgresql://localhost:5433/catalog");
    }

    // Addresses live only in the -dev files: a service started without a profile gets none, and fails loudly
    @Test
    void withoutAProfileThereIsNoDatabaseAddress() {
        assertThat(mvc.get().uri("/catalog-service/default"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.propertySources[*].source['spring.datasource.url']").asArray().isEmpty();
    }

    // A name without its own file is not an error: the service gets only the settings shared by all services
    @Test
    void unknownServiceGetsOnlyTheSharedSettings() {
        assertThat(mvc.get().uri("/no-such-service/default"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.propertySources[*].name").asArray()
                .containsExactly("file:../config-repo/application.properties");
    }
}
