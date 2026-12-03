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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.function.Consumer;
import org.springaicommunity.watsonx.auth.WatsonxAiAuthentication;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * API implementation of watsonx.ai gateway text-to-speech API.
 *
 * @author Arnab Nandy
 * @since 2.2.0
 */
public class WatsonxAiTextToSpeechApi {

	public static final String DEFAULT_SPEECH_ENDPOINT = "/ml/gateway/v1/audio/speech";

	public static final String DEFAULT_VERSION = "2024-03-14";

	private final RestClient restClient;

	private final WebClient webClient;

	private final WatsonxAiAuthentication watsonxAiAuthentication;

	private final ResponseErrorHandler responseErrorHandler;

	private final String speechEndpoint;

	private final String version;

	public WatsonxAiTextToSpeechApi(final String baseUrl, final String speechEndpoint, final String version,
			final String apiKey, final RestClient.Builder restClientBuilder, final WebClient.Builder webClientBuilder,
			final ResponseErrorHandler responseErrorHandler) {

		this.speechEndpoint = speechEndpoint;
		this.version = version;
		this.watsonxAiAuthentication = new WatsonxAiAuthentication(apiKey);
		this.responseErrorHandler = responseErrorHandler;

		final Consumer<HttpHeaders> defaultHeaders = headers -> {
			headers.setAccept(List.of(MediaType.ALL));
		};

		this.restClient = restClientBuilder.baseUrl(baseUrl)
			.defaultStatusHandler(responseErrorHandler)
			.defaultHeaders(defaultHeaders)
			.build();

		this.webClient = webClientBuilder.baseUrl(baseUrl).defaultHeaders(defaultHeaders).build();
	}

	/**
	 * Synchronous call to watsonx.ai text-to-speech gateway API.
	 * @param request the text-to-speech request
	 * @return the response entity containing audio bytes
	 */
	public ResponseEntity<byte[]> textToSpeech(final WatsonxAiTextToSpeechRequest request) {
		Assert.notNull(request, "Watsonx.ai text-to-speech request cannot be null");

		return this.restClient.post().uri(uriBuilder -> {
			uriBuilder.path(this.speechEndpoint);
			if (StringUtils.hasText(this.version)) {
				uriBuilder.queryParam("version", this.version);
			}
			return uriBuilder.build();
		})
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.watsonxAiAuthentication.getAccessToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body(request)
			.retrieve()
			.toEntity(byte[].class);
	}

	/**
	 * Asynchronous streaming call to watsonx.ai text-to-speech gateway API.
	 * @param request the text-to-speech request
	 * @return a Flux stream of audio byte chunks
	 */
	public Flux<byte[]> stream(final WatsonxAiTextToSpeechRequest request) {
		Assert.notNull(request, "Watsonx.ai text-to-speech request cannot be null");

		WatsonxAiTextToSpeechRequest payload = StringUtils.hasText(request.streamFormat()) ? request
				: request.toBuilder().streamFormat(WatsonxAiTextToSpeechRequest.STREAM_FORMAT_AUDIO).build();

		return Flux.defer(() -> this.webClient.post().uri(uriBuilder -> {
			uriBuilder.path(this.speechEndpoint);
			if (StringUtils.hasText(this.version)) {
				uriBuilder.queryParam("version", this.version);
			}
			return uriBuilder.build();
		})
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.watsonxAiAuthentication.getAccessToken())
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.ALL)
			.body(Mono.just(payload), WatsonxAiTextToSpeechRequest.class)
			.retrieve()
			.onStatus(HttpStatusCode::isError, this::toStreamError)
			.bodyToFlux(byte[].class));
	}

	private Mono<Throwable> toStreamError(final ClientResponse response) {
		return response.bodyToMono(byte[].class)
			.onErrorReturn(ex -> !(ex instanceof Error), new byte[0])
			.defaultIfEmpty(new byte[0])
			.map(body -> toError(response.request().getURI(), response.request().getMethod(), response.request(),
					response.statusCode(), response.headers().asHttpHeaders(), body));
	}

	private Throwable toError(final URI uri, final HttpMethod method, final HttpRequest request,
			final HttpStatusCode status, final HttpHeaders headers, final byte[] body) {
		BufferedClientHttpResponse bufferedResponse = new BufferedClientHttpResponse(status, headers, body);
		try {
			if (this.responseErrorHandler.hasError(bufferedResponse)) {
				this.responseErrorHandler.handleError(uri, method, bufferedResponse);
			}
		}
		catch (IOException | RuntimeException ex) {
			return ex;
		}
		return WebClientResponseException.create(status, bufferedResponse.getStatusText(), headers, body, null,
				request);
	}

	private static final class BufferedClientHttpResponse implements ClientHttpResponse {

		private final HttpStatusCode status;

		private final HttpHeaders headers;

		private final byte[] body;

		private BufferedClientHttpResponse(final HttpStatusCode status, final HttpHeaders headers, final byte[] body) {
			this.status = status;
			this.headers = headers;
			this.body = body;
		}

		@Override
		public HttpStatusCode getStatusCode() {
			return this.status;
		}

		@Override
		public String getStatusText() {
			HttpStatus resolved = HttpStatus.resolve(this.status.value());
			return resolved != null ? resolved.getReasonPhrase() : "";
		}

		@Override
		public HttpHeaders getHeaders() {
			return this.headers;
		}

		@Override
		public InputStream getBody() {
			return new ByteArrayInputStream(this.body);
		}

		@Override
		public void close() {
		}

	}

}
