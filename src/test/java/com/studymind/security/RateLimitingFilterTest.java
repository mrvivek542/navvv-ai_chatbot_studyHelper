package com.studymind.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class RateLimitingFilterTest {

    @Test
    void unauthenticatedRequestsFromSameIpShareLimitWithoutAllocatingSession() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter();
        FilterChain chain = mock(FilterChain.class);

        for (int i = 0; i < 30; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/chat/send");
            req.setRemoteAddr("198.51.100.10");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertEquals(200, res.getStatus());
            assertNull(req.getSession(false), "RateLimitingFilter must not allocate anonymous HTTP sessions");
        }

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/chat/send");
        blockedReq.setRemoteAddr("198.51.100.10");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, chain);

        assertEquals(429, blockedRes.getStatus());
        assertNull(blockedReq.getSession(false));
        assertTrue(blockedRes.getContentAsString().contains("429"));
    }

    @Test
    void differentAuthenticatedUsersOnSameIpHaveSeparateBuckets() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter();
        FilterChain chain = mock(FilterChain.class);
        Principal alice = () -> "alice";
        Principal bob = () -> "bob";

        for (int i = 0; i < 30; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/chat/send");
            req.setRemoteAddr("198.51.100.20");
            req.setUserPrincipal(alice);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertEquals(200, res.getStatus());
        }

        MockHttpServletRequest bobReq = new MockHttpServletRequest("POST", "/api/chat/send");
        bobReq.setRemoteAddr("198.51.100.20");
        bobReq.setUserPrincipal(bob);
        MockHttpServletResponse bobRes = new MockHttpServletResponse();
        filter.doFilter(bobReq, bobRes, chain);

        assertEquals(200, bobRes.getStatus());
    }
}
