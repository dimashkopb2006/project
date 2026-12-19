package kz.freelance.marketplace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

class ModerationPolicyTests {
    private final OrderRepo orders = mock(OrderRepo.class);
    private final ComplaintRepo complaints = mock(ComplaintRepo.class);
    private final UserRepo users = mock(UserRepo.class);
    private final ModerationService moderation = new ModerationService(orders, mock(BidRepo.class),
        complaints, mock(MarketplaceService.class), users);
    private final AppUser customer = user(1L, "CUSTOMER");
    private final AppUser freelancer = user(2L, "FREELANCER");
    private final ProjectOrder order = new ProjectOrder();

    @AfterEach void clearSession() { SecurityContextHolder.clearContext(); }

    @Test void complaintCanSuspendOnlyTheReportedFreelancer() {
        order.id = 10L;
        order.customer = customer;
        Bid conversation = new Bid();
        conversation.order = order;
        conversation.freelancer = freelancer;
        Complaint complaint = new Complaint(order, customer, conversation, ComplaintReason.ABUSE, "Жалоба");
        when(complaints.findForUpdate(3L)).thenReturn(Optional.of(complaint));
        when(users.findModeratableForUpdate(2L)).thenReturn(Optional.of(freelancer));

        assertThrows(IllegalArgumentException.class, () -> moderation.resolve(3L, "Проверено", "HIDE_ORDER", null));
        assertFalse(complaint.isClosed());
        verifyNoInteractions(orders);

        moderation.resolve(3L, "Проверено", "SUSPEND", 7);
        assertTrue(complaint.isClosed());
        assertNotNull(freelancer.suspendedUntil);
        assertEquals("Проверено", freelancer.suspensionReason);
        assertNull(customer.suspendedUntil);
        moderation.reinstate(2L);
        assertNull(freelancer.suspendedUntil);
    }

    @Test void resolvingAnOrderComplaintHidesTheOrderAndPreservesItsState() {
        order.id = 10L;
        order.customer = customer;
        order.moderationStatus = "APPROVED";
        Complaint complaint = new Complaint(order, freelancer, null, ComplaintReason.SPAM, "Реклама");
        when(complaints.findForUpdate(4L)).thenReturn(Optional.of(complaint));
        when(orders.findForUpdate(10L)).thenReturn(Optional.of(order));

        assertThrows(IllegalArgumentException.class, () -> moderation.resolve(4L, "Проверено", "SUSPEND", 7));
        moderation.resolve(4L, "Объявление содержит рекламу", "HIDE_ORDER", null);
        assertTrue(complaint.isClosed());
        assertEquals("REJECTED", order.getModerationStatus());
        assertEquals("OPEN", order.getStatus());
        assertEquals("Объявление содержит рекламу", order.getModerationNote());
    }

    @Test void adminCanSuspendACustomerWithAReasonAndRestoreAccess() {
        when(users.findModeratableForUpdate(customer.id)).thenReturn(Optional.of(customer));

        assertThrows(IllegalArgumentException.class, () -> moderation.suspendAccount(customer.id, 3, " "));
        assertNull(customer.suspendedUntil);
        assertEquals(moderation.suspendAccount(customer.id, 3, "Повторный спам"), customer.suspendedUntil);
        assertEquals("Повторный спам", customer.suspensionReason);

        moderation.reinstate(customer.id);
        assertNull(customer.suspendedUntil);
        assertNull(customer.suspensionReason);
    }

    @Test void aNonModeratableAccountCannotBeSuspended() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> moderation.suspendAccount(99L, 1, "Причина"));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CUSTOMER", "FREELANCER"})
    void existingParticipantSessionCannotPostAfterSuspension(String role) throws Exception {
        AppUser participant = role.equals("CUSTOMER") ? customer : freelancer;
        AccountSuspension suspensions = mock(AccountSuspension.class);
        when(suspensions.active(participant.email)).thenReturn(Optional.of(participant));
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
            participant.email, null, AuthorityUtils.createAuthorityList("ROLE_" + role)));
        String path = role.equals("CUSTOMER") ? "/orders" : "/orders/10/bids";
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new SuspensionFilter(suspensions).doFilter(request, response, chain);

        assertEquals("/suspended", response.getRedirectedUrl());
        assertNull(chain.getRequest());
    }

    private static AppUser user(Long id, String role) {
        AppUser user = new AppUser(role, id + "@example.test", "unused", role, "");
        user.id = id;
        return user;
    }
}
