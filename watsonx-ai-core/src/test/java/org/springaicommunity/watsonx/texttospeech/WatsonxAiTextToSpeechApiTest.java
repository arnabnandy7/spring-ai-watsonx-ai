/*
 * Copyright 2026 the original author or authors.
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

package org.springaicommunity.watsonx.texttospeech;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedConstruction;
import org.springaicommunity.watsonx.auth.StubWatsonxAiAuthentication;
import org.springaicommunity.watsonx.auth.WatsonxAiAuthentication;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.codec.HttpMessageEncoder;
import org.springframework.mock.http.client.reactive.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.BodyInserter;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Unit tests for {@link WatsonxAiTextToSpeechApi}.
 *
 * @author Arnab Nandy
 * @since 2.2.0
 */
class WatsonxAiTextToSpeechApiTest {

	private static final String BASE_URL = "https://us-south.ml.cloud.ibm.com";

	private static final String BAD_REQUEST_BODY = """
			{"errors":[{"code":"invalid_request","message":"Invalid speech request"}],"status_code":400}""";

	private static final String SERVICE_UNAVAILABLE_BODY = """
			{"errors":[{"code":"service_unavailable","message":"Try again later"}],"status_code":503}""";

	private static WatsonxAiTextToSpeechRequest sampleRequest() {
		return WatsonxAiTextToSpeechRequest.builder()
			.input("Hello from gateway")
			.model("tts-model")
			.voice("tts-voice")
			.speed(1.25)
			.responseFormat("mp3")
			.instructions("Speak clearly")
			.build();
	}

	@Nested
	@ExtendWith(StubWatsonxAiAuthentication.class)
	class SynchronousTests {

		@Test
		void textToSpeechSendsExpectedRequestAndReturnsAudioBytes() {
			RestClient.Builder restClientBuilder = RestClient.builder();
			MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
			byte[] audioBytes = new byte[] { 1, 2, 3, 4 };

			server.expect(requestTo(BASE_URL + "/ml/gateway/v1/audio/speech?version=2024-03-14"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + StubWatsonxAiAuthentication.ACCESS_TOKEN))
				.andExpect(content().contentType(MediaType.APPLICATION_JSON))
				.andExpect(content().json("""
						{
						  "input": "Hello from gateway",
						  "model": "tts-model",
						  "voice": "tts-voice",
						  "speed": 1.25,
						  "response_format": "mp3",
						  "instructions": "Speak clearly"
						}
						""", true))
				.andRespond(withSuccess(audioBytes, MediaType.APPLICATION_OCTET_STREAM));

			WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(BASE_URL,
					WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, WatsonxAiTextToSpeechApi.DEFAULT_VERSION,
					"test-api-key", restClientBuilder, WebClient.builder(), RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

			ResponseEntity<byte[]> response = api.textToSpeech(sampleRequest());

			assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
			assertThat(response.getBody()).isEqualTo(audioBytes);
			server.verify();
		}

		@Test
		void textToSpeechOmitsVersionWhenBlank() {
			RestClient.Builder restClientBuilder = RestClient.builder();
			MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
			byte[] audioBytes = new byte[] { 9, 8 };

			server.expect(requestTo(BASE_URL + "/ml/gateway/v1/audio/speech"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess(audioBytes, MediaType.APPLICATION_OCTET_STREAM));

			WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(BASE_URL,
					WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, "", "test-api-key", restClientBuilder,
					WebClient.builder(), RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

			ResponseEntity<byte[]> response = api.textToSpeech(sampleRequest());

			assertThat(response.getBody()).isEqualTo(audioBytes);
			server.verify();
		}

		@Test
		void textToSpeechThrowsOnNullRequest() {
			WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(BASE_URL,
					WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, WatsonxAiTextToSpeechApi.DEFAULT_VERSION,
					"test-api-key", RestClient.builder(), WebClient.builder(),
					RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

			assertThatThrownBy(() -> api.textToSpeech(null)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Watsonx.ai text-to-speech request cannot be null");
		}

		@Test
		void textToSpeechPropagatesClientAndServerErrors() {
			RestClient.Builder restClientBuilder = RestClient.builder();
			MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
			server.expect(requestTo(BASE_URL + "/ml/gateway/v1/audio/speech?version=2024-03-14"))
				.andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
					.body(BAD_REQUEST_BODY));

			WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(BASE_URL,
					WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, WatsonxAiTextToSpeechApi.DEFAULT_VERSION,
					"test-api-key", restClientBuilder, WebClient.builder(), RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

			assertThatThrownBy(() -> api.textToSpeech(sampleRequest())).isInstanceOf(NonTransientAiException.class)
				.hasMessageContaining("invalid_request");
			server.verify();
		}

	}

	@Nested
	@ExtendWith(StubWatsonxAiAuthentication.class)
	class StreamingTests {

		@Test
		void streamSetsAudioStreamFormatAndReturnsChunks() {
			byte[] chunk1 = new byte[] { 1, 2, 3 };
			byte[] chunk2 = new byte[] { 4, 5, 6 };

			AtomicReference<URI> capturedUri = new AtomicReference<>();
			AtomicReference<String> capturedAuth = new AtomicReference<>();
			AtomicReference<String> capturedBody = new AtomicReference<>();

			WebClient.Builder webClientBuilder = WebClient.builder().exchangeFunction(request -> {
				capturedUri.set(request.url());
				capturedAuth.set(request.headers().getFirst(HttpHeaders.AUTHORIZATION));
				capturedBody.set(readRequestBody(request));

				Flux<DataBuffer> body = Flux.just(chunk1, chunk2).map(DefaultDataBufferFactory.sharedInstance::wrap);
				return Mono.just(ClientResponse.create(HttpStatus.OK)
					.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE)
					.body(body)
					.request(httpRequest(request))
					.build());
			});

			WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(BASE_URL,
					WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, WatsonxAiTextToSpeechApi.DEFAULT_VERSION,
					"test-api-key", RestClient.builder(), webClientBuilder, RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

			List<byte[]> chunks = api.stream(sampleRequest()).collectList().block();

			assertThat(chunks).containsExactly(chunk1, chunk2);
			assertThat(capturedUri.get().toString())
				.isEqualTo(BASE_URL + "/ml/gateway/v1/audio/speech?version=2024-03-14");
			assertThat(capturedAuth.get()).isEqualTo("Bearer " + StubWatsonxAiAuthentication.ACCESS_TOKEN);
			assertThat(capturedBody.get()).contains("\"stream_format\":\"audio\"")
				.doesNotContain("project_id")
				.doesNotContain("space_id");
		}

		@Test
		void streamUsesResponseErrorHandlerForClientAndServerErrors() {
			Throwable clientError = streamError(HttpStatus.BAD_REQUEST, BAD_REQUEST_BODY,
					RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);
			Throwable serverError = streamError(HttpStatus.SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE_BODY,
					RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

			assertThat(clientError).isInstanceOf(NonTransientAiException.class).hasMessageContaining("invalid_request");
			assertThat(serverError).isInstanceOf(TransientAiException.class)
				.hasMessageContaining("service_unavailable");
		}

		@Test
		void streamFallsBackToWebClientResponseExceptionWhenHandlerDoesNotThrow() {
			Throwable error = streamError(HttpStatus.BAD_REQUEST, BAD_REQUEST_BODY, response -> false);

			assertThat(error).isInstanceOfSatisfying(WebClientResponseException.class, ex -> {
				assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
				assertThat(ex.getResponseBodyAsString()).isEqualTo(BAD_REQUEST_BODY);
			});
		}

		@Test
		void streamUsesCustomErrorHandler() {
			ResponseErrorHandler customHandler = new ResponseErrorHandler() {
				@Override
				public boolean hasError(ClientHttpResponse response) {
					return true;
				}

				@Override
				public void handleError(URI url, HttpMethod method, ClientHttpResponse response) throws IOException {
					throw new IllegalStateException(
							method + " " + url.getPath() + " -> " + response.getStatusCode().value());
				}
			};

			Throwable error = streamError(HttpStatus.BAD_REQUEST, BAD_REQUEST_BODY, customHandler);

			assertThat(error).isInstanceOf(IllegalStateException.class)
				.hasMessage("POST /ml/gateway/v1/audio/speech -> 400");
		}

		@Test
		void streamThrowsOnNullRequest() {
			WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(BASE_URL,
					WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, WatsonxAiTextToSpeechApi.DEFAULT_VERSION,
					"test-api-key", RestClient.builder(), WebClient.builder(),
					RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

			assertThatThrownBy(() -> api.stream(null)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Watsonx.ai text-to-speech request cannot be null");
		}

	}

	@Test
	void streamFetchesFreshTokenOnEachSubscription() {
		List<String> authorizationHeaders = new CopyOnWriteArrayList<>();
		WebClient.Builder webClientBuilder = WebClient.builder().exchangeFunction(request -> {
			authorizationHeaders.add(request.headers().getFirst(HttpHeaders.AUTHORIZATION));
			return Mono.just(ClientResponse.create(HttpStatus.OK)
				.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE)
				.body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(new byte[] { 1 })))
				.build());
		});

		AtomicInteger tokenCounter = new AtomicInteger();
		WatsonxAiAuthentication authentication;
		WatsonxAiTextToSpeechApi api;
		try (MockedConstruction<WatsonxAiAuthentication> constructed = mockConstruction(WatsonxAiAuthentication.class,
				(mockAuth, context) -> when(mockAuth.getAccessToken())
					.thenAnswer(inv -> "token-" + tokenCounter.incrementAndGet()))) {
			api = new WatsonxAiTextToSpeechApi(BASE_URL, WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT,
					WatsonxAiTextToSpeechApi.DEFAULT_VERSION, "test-api-key", RestClient.builder(), webClientBuilder,
					response -> false);
			authentication = constructed.constructed().get(0);
		}

		Flux<byte[]> flux = api.stream(sampleRequest());
		verify(authentication, never()).getAccessToken();

		flux.blockLast();
		flux.blockLast();

		assertThat(authorizationHeaders).containsExactly("Bearer token-1", "Bearer token-2");
	}

	private static Throwable streamError(HttpStatus status, String body, ResponseErrorHandler errorHandler) {
		WebClient.Builder webClientBuilder = WebClient.builder()
			.exchangeFunction(request -> Mono.just(ClientResponse.create(status)
				.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
				.body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(body.getBytes(StandardCharsets.UTF_8))))
				.request(httpRequest(request))
				.build()));

		WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(BASE_URL,
				WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, WatsonxAiTextToSpeechApi.DEFAULT_VERSION,
				"test-api-key", RestClient.builder(), webClientBuilder, errorHandler);
		return catchThrowable(() -> api.stream(sampleRequest()).collectList().block());
	}

	private static String readRequestBody(ClientRequest request) {
		MockClientHttpRequest mockRequest = new MockClientHttpRequest(request.method(), request.url());
		BodyInserter.Context context = new BodyInserter.Context() {
			@Override
			public List<org.springframework.http.codec.HttpMessageWriter<?>> messageWriters() {
				return ExchangeStrategies.withDefaults().messageWriters();
			}

			@Override
			public java.util.Optional<org.springframework.http.server.reactive.ServerHttpRequest> serverRequest() {
				return java.util.Optional.empty();
			}

			@Override
			public Map<String, Object> hints() {
				return Map.of();
			}
		};
		request.body().insert(mockRequest, context).block();
		return mockRequest.getBodyAsString().block();
	}

	private static HttpRequest httpRequest(ClientRequest request) {
		return new HttpRequest() {
			@Override
			public HttpMethod getMethod() {
				return request.method();
			}

			@Override
			public URI getURI() {
				return request.url();
			}

			@Override
			public Map<String, Object> getAttributes() {
				return request.attributes();
			}

			@Override
			public HttpHeaders getHeaders() {
				return request.headers();
			}
		};
	}

}
