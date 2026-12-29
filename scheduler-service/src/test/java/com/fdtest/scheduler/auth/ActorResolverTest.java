package com.fdtest.scheduler.auth;

import com.fdtest.scheduler.web.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ActorResolverTest {

    private final ActorResolver resolver = new ActorResolver();

    @Test
    void resolvesGatewayIdentityHeaders() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-User-Id", "7");
        request.addHeader("X-Username", "tester01");
        request.addHeader("X-User-Role", "USER");

        Actor actor = resolver.resolve(request);
        assertEquals(7L, actor.id());
        assertEquals("tester01", actor.username());
        assertEquals("USER", actor.role());
    }

    @Test
    void rejectsMissingOrInvalidIdentity() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        ApiException missing = assertThrows(ApiException.class, () -> resolver.resolve(request));
        assertEquals(401, missing.getStatus());

        request.addHeader("X-User-Id", "not-a-number");
        ApiException invalid = assertThrows(ApiException.class, () -> resolver.resolve(request));
        assertEquals(401, invalid.getStatus());
    }
}