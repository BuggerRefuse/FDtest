package com.fdtest.platform.instance;

import com.fdtest.platform.common.BusinessException;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

@Component
public class SchedulerClient {

    private final RestClient restClient;
    private final SchedulerProperties properties;

    public SchedulerClient(SchedulerProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
        requestFactory.setReadTimeout(properties.getReadTimeoutMs());
        this.restClient = RestClient.builder()
                .baseUrl(trimTrailingSlash(properties.getBaseUrl()))
                .requestFactory(requestFactory)
                .build();
    }

    public SchedulerInstance create(String sceneId, Actor actor) {
        try {
            return restClient.post()
                    .uri("/instances")
                    .headers(headers -> applyIdentity(headers, actor))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("scene_id", sceneId))
                    .retrieve()
                    .body(SchedulerInstance.class);
        } catch (RestClientResponseException ex) {
            throw mapError(ex);
        } catch (ResourceAccessException ex) {
            throw new BusinessException(503, "scheduler unavailable");
        }
    }

    public Map<String, Object> stats(Actor actor) {
        try {
            Map<String, Object> result = restClient.get()
                    .uri("/instances/stats")
                    .headers(headers -> applyIdentity(headers, actor))
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
            return result == null ? Map.of() : result;
        } catch (RestClientResponseException ex) {
            throw mapError(ex);
        } catch (ResourceAccessException ex) {
            throw new BusinessException(503, "scheduler unavailable");
        }
    }

    public List<SchedulerInstance> list(Actor actor) {
        try {
            List<SchedulerInstance> result = restClient.get()
                    .uri("/instances")
                    .headers(headers -> applyIdentity(headers, actor))
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<SchedulerInstance>>() {
                    });
            return result == null ? List.of() : result;
        } catch (RestClientResponseException ex) {
            throw mapError(ex);
        } catch (ResourceAccessException ex) {
            throw new BusinessException(503, "scheduler unavailable");
        }
    }

    public SchedulerInstance get(String instanceId, Actor actor) {
        try {
            return restClient.get()
                    .uri("/instances/{instanceId}", instanceId)
                    .headers(headers -> applyIdentity(headers, actor))
                    .retrieve()
                    .body(SchedulerInstance.class);
        } catch (RestClientResponseException ex) {
            throw mapError(ex);
        } catch (ResourceAccessException ex) {
            throw new BusinessException(503, "scheduler unavailable");
        }
    }

    public void delete(String instanceId, Actor actor) {
        try {
            restClient.delete()
                    .uri("/instances/{instanceId}", instanceId)
                    .headers(headers -> applyIdentity(headers, actor))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw mapError(ex);
        } catch (ResourceAccessException ex) {
            throw new BusinessException(503, "scheduler unavailable");
        }
    }

    public SchedulerVerifyResponse verify(String instanceId, String verifyPath, String flag, Actor actor) {
        try {
            SchedulerVerifyResponse response = restClient.post()
                    .uri(properties.getInstanceProxyPrefix() + "/{instanceId}" + verifyPath, instanceId)
                    .headers(headers -> applyIdentity(headers, actor))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("flag", flag))
                    .retrieve()
                    .body(SchedulerVerifyResponse.class);
            if (response == null) {
                throw new BusinessException(502, "invalid scheduler verify response");
            }
            return response;
        } catch (RestClientResponseException ex) {
            throw mapError(ex);
        } catch (ResourceAccessException ex) {
            throw new BusinessException(503, "scheduler unavailable");
        }
    }

    private void applyIdentity(org.springframework.http.HttpHeaders headers, Actor actor) {
        headers.set("X-User-Id", String.valueOf(actor.id()));
        headers.set("X-Username", actor.username());
        headers.set("X-User-Role", actor.role());
    }

    private BusinessException mapError(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        return switch (status) {
            case 400 -> new BusinessException(400, "scheduler rejected request");
            case 401, 403 -> new BusinessException(403, "scheduler permission denied");
            case 404 -> new BusinessException(404, "instance not found");
            case 409 -> new BusinessException(409, "insufficient resources for scenario");
            case 429 -> new BusinessException(429, "instance quota exceeded");
            default -> new BusinessException(502, "scheduler request failed");
        };
    }

    private String trimTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "http://localhost:8082";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}