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
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.audio.tts.TextToSpeechPrompt;
import org.springframework.ai.audio.tts.TextToSpeechResponse;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Live integration tests for {@link WatsonxAiTextToSpeechModel} against the watsonx.ai
 * model gateway ({@code POST /ml/gateway/v1/audio/speech}). Needs
 * {@code WATSONX_AI_API_KEY}, {@code WATSONX_AI_URL}, {@code WATSONX_AI_TTS_MODEL} and
 * {@code WATSONX_AI_TTS_VOICE}, and is skipped without them.
 *
 * @author Arnab Nandy
 * @since 2.2.0
 */
@EnabledIfEnvironmentVariable(named = "WATSONX_AI_API_KEY", matches = ".+")
@EnabledIfEnvironmentVariable(named = "WATSONX_AI_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "WATSONX_AI_TTS_MODEL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "WATSONX_AI_TTS_VOICE", matches = ".+")
class WatsonxAiTextToSpeechModelIT {

	@Test
	void callSynthesizesAudio() {
		TextToSpeechResponse response = speechModel().call(new TextToSpeechPrompt("Hello from Spring AI watsonx.ai."));

		assertThat(response).isNotNull();
		assertThat(response.getResult()).isNotNull();
		assertThat(response.getResult().getOutput()).isNotEmpty();
	}

	@Test
	void streamSynthesizesAudioChunks() {
		List<TextToSpeechResponse> responses = speechModel()
			.stream(new TextToSpeechPrompt("Streaming audio test from Spring AI watsonx.ai."))
			.collectList()
			.block();

		assertThat(responses).isNotNull().isNotEmpty();
		int totalBytes = responses.stream().mapToInt(r -> r.getResult().getOutput().length).sum();
		assertThat(totalBytes).isGreaterThan(0);
	}

	@Test
	void callWithRuntimeOptions() {
		WatsonxAiTextToSpeechOptions options = WatsonxAiTextToSpeechOptions.builder()
			.speed(1.1)
			.responseFormat("wav")
			.build();

		TextToSpeechResponse response = speechModel()
			.call(new TextToSpeechPrompt("Runtime options test for watsonx.ai gateway.", options));

		assertThat(response).isNotNull();
		assertThat(response.getResult()).isNotNull();
		assertThat(response.getResult().getOutput()).isNotEmpty();
	}

	@Test
	void invalidModelFailsCallAndStream() {
		WatsonxAiTextToSpeechOptions invalidOptions = WatsonxAiTextToSpeechOptions.builder()
			.model("no-such-tts-model")
			.build();
		WatsonxAiTextToSpeechModel model = speechModel();

		Throwable callError = catchThrowable(() -> model.call(new TextToSpeechPrompt("Hello", invalidOptions)));
		Throwable streamError = catchThrowable(
				() -> model.stream(new TextToSpeechPrompt("Hello", invalidOptions)).collectList().block());

		assertThat(callError).isInstanceOf(NonTransientAiException.class);
		assertThat(streamError).isInstanceOf(NonTransientAiException.class);
	}

	private static WatsonxAiTextToSpeechModel speechModel() {
		String version = System.getenv("WATSONX_AI_TTS_VERSION");
		if (version == null) {
			version = WatsonxAiTextToSpeechApi.DEFAULT_VERSION;
		}

		WatsonxAiTextToSpeechApi api = new WatsonxAiTextToSpeechApi(System.getenv("WATSONX_AI_URL"),
				WatsonxAiTextToSpeechApi.DEFAULT_SPEECH_ENDPOINT, version, System.getenv("WATSONX_AI_API_KEY"),
				RestClient.builder(), WebClient.builder(), RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER);

		WatsonxAiTextToSpeechOptions defaultOptions = WatsonxAiTextToSpeechOptions.builder()
			.model(System.getenv("WATSONX_AI_TTS_MODEL"))
			.voice(System.getenv("WATSONX_AI_TTS_VOICE"))
			.build();

		return WatsonxAiTextToSpeechModel.builder()
			.watsonxAiTextToSpeechApi(api)
			.options(defaultOptions)
			.retryTemplate(RetryUtils.SHORT_RETRY_TEMPLATE)
			.build();
	}

}
