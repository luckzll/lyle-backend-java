package com.example.aiapp.infrastructure.client;

import com.example.aiapp.experience.GuestWeeklyReportUpstreamException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.reactive.MockClientHttpRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiServiceClientGuestWeeklyReportTest {

    @Test
    void forwardsGenerateAndQuotaToPythonExperiencePaths() throws Exception {
        var captured = new AtomicReference<MockClientHttpRequest>();
        WebClient webClient = WebClient.builder().baseUrl("http://python-service")
                .exchangeFunction(request -> {
                    var outgoing = new MockClientHttpRequest(request.method(), request.url());
                    captured.set(outgoing);
                    return request.writeTo(outgoing, ExchangeStrategies.withDefaults()).then(Mono.just(
                            ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                                    .body("{\"ok\":true,\"markdown\":\"## 本周进展\"}").build()));
                }).build();
        AiServiceClient client = new AiServiceClient(webClient);

        client.generateGuestWeeklyReport("guest-visitor-01", "本周完成访客首页评审，文档解析偶发超时，下周补齐下载验收。");
        assertThat(captured.get().getMethod()).isEqualTo(HttpMethod.POST);
        assertThat(captured.get().getURI().getPath()).isEqualTo("/ai/experience/guest-weekly-reports/guest-visitor-01");
        ObjectMapper mapper = new ObjectMapper();
        assertThat(mapper.readTree(captured.get().getBodyAsString().block()).get("notes").asText())
                .contains("访客首页评审");
        assertThat(mapper.readTree(captured.get().getBodyAsString().block()).has("guestFree")).isFalse();

        client.getGuestWeeklyReportQuota("guest-visitor-01");
        assertThat(captured.get().getMethod()).isEqualTo(HttpMethod.GET);
        assertThat(captured.get().getURI().getPath())
                .isEqualTo("/ai/experience/guest-weekly-reports/guest-visitor-01/quota");
    }

    @Test
    void preservesPythonConflictCodesWithoutLeakingBodies() {
        WebClient webClient = WebClient.builder().baseUrl("http://python-service")
                .exchangeFunction(request -> Mono.just(
                        ClientResponse.create(HttpStatus.CONFLICT).header("Content-Type", "application/json")
                                .body("{\"ok\":false,\"code\":\"login_required\",\"message\":\"secret notes should not leak\"}")
                                .build()))
                .build();

        assertThatThrownBy(() -> new AiServiceClient(webClient)
                .generateGuestWeeklyReport("guest-visitor-01", "本周完成访客首页评审，文档解析偶发超时，下周补齐下载验收。"))
                .isInstanceOf(GuestWeeklyReportUpstreamException.class)
                .satisfies(error -> {
                    GuestWeeklyReportUpstreamException exception = (GuestWeeklyReportUpstreamException) error;
                    assertThat(exception.status()).isEqualTo(409);
                    assertThat(exception.pythonCode()).isEqualTo("login_required");
                    assertThat(exception.getMessage()).doesNotContain("secret notes");
                });
    }
}
