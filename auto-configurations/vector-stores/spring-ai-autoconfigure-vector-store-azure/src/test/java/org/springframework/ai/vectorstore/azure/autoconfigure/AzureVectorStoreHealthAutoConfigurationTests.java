/*
 * Copyright 2023-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.ai.vectorstore.azure.autoconfigure;

import java.util.Optional;

import com.azure.core.exception.ResourceNotFoundException;
import com.azure.search.documents.SearchClient;
import org.junit.jupiter.api.Test;

import org.springframework.ai.vectorstore.azure.AzureVectorStore;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * Tests for {@link AzureVectorStoreHealthAutoConfiguration}.
 */
class AzureVectorStoreHealthAutoConfigurationTests {

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(AzureVectorStoreHealthAutoConfiguration.class));

	@Test
	void healthIndicatorRegisteredWhenAzureVectorStorePresent() {
		this.contextRunner.withUserConfiguration(MockStoreConfiguration.class)
			.run(context -> assertThat(context).hasSingleBean(AzureVectorStoreHealthIndicator.class)
				.hasBean("azureVectorStoreHealthIndicator"));
	}

	@Test
	void healthIndicatorNotRegisteredWithoutAzureVectorStore() {
		this.contextRunner.run(context -> assertThat(context).doesNotHaveBean(HealthIndicator.class));
	}

	@Test
	void healthIndicatorReportsUpWithIndexDetails() {
		this.contextRunner.withUserConfiguration(MockStoreConfiguration.class).run(context -> {
			SearchClient searchClient = context.getBean(SearchClient.class);
			given(searchClient.getIndexName()).willReturn("spring_ai_azure_vector_store");
			given(searchClient.getDocumentCount()).willReturn(42L);

			Health health = context.getBean(HealthIndicator.class).health();

			assertThat(health.getStatus()).isEqualTo(Status.UP);
			assertThat(health.getDetails()).containsEntry("index", "spring_ai_azure_vector_store")
				.containsEntry("documentCount", 42L);
		});
	}

	@Test
	void healthIndicatorReportsDownWhenIndexMissing() {
		this.contextRunner.withUserConfiguration(MockStoreConfiguration.class).run(context -> {
			SearchClient searchClient = context.getBean(SearchClient.class);
			given(searchClient.getDocumentCount())
				.willThrow(new ResourceNotFoundException("No index with the name 'missing' was found", null));

			Health health = context.getBean(HealthIndicator.class).health();

			assertThat(health.getStatus()).isEqualTo(Status.DOWN);
			assertThat(health.getDetails()).containsKey("error");
		});
	}

	@Test
	void healthIndicatorReportsDownOnConnectionFailure() {
		this.contextRunner.withUserConfiguration(MockStoreConfiguration.class).run(context -> {
			SearchClient searchClient = context.getBean(SearchClient.class);
			given(searchClient.getDocumentCount()).willThrow(new RuntimeException("Connection refused"));

			assertThat(context.getBean(HealthIndicator.class).health().getStatus()).isEqualTo(Status.DOWN);
		});
	}

	@Test
	void healthIndicatorNotRegisteredWhenDisabled() {
		this.contextRunner.withUserConfiguration(MockStoreConfiguration.class)
			.withPropertyValues("management.health.azurevectorstore.enabled=false")
			.run(context -> assertThat(context).doesNotHaveBean(AzureVectorStoreHealthIndicator.class)
				.doesNotHaveBean("azureVectorStoreHealthIndicator"));
	}

	@Test
	void healthIndicatorBacksOffWhenCustomBeanProvided() {
		this.contextRunner.withUserConfiguration(MockStoreConfiguration.class, CustomHealthIndicatorConfiguration.class)
			.run(context -> {
				assertThat(context).doesNotHaveBean(AzureVectorStoreHealthIndicator.class);
				assertThat(context.getBean(HealthIndicator.class).health().getStatus()).isEqualTo(Status.UNKNOWN);
			});
	}

	@Configuration(proxyBeanMethods = false)
	static class MockStoreConfiguration {

		@Bean
		SearchClient searchClient() {
			return mock(SearchClient.class);
		}

		@Bean
		AzureVectorStore azureVectorStore(SearchClient searchClient) {
			AzureVectorStore store = mock(AzureVectorStore.class);
			given(store.getNativeClient()).willReturn(Optional.of(searchClient));
			return store;
		}

	}

	@Configuration(proxyBeanMethods = false)
	static class CustomHealthIndicatorConfiguration {

		@Bean(name = "azureVectorStoreHealthIndicator")
		HealthIndicator azureVectorStoreHealthIndicator() {
			return () -> Health.unknown().build();
		}

	}

}
