package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.identity.IdentityPort;
import com.collabhub.platform.mail.MailMessage;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.AcceptInvitationRequest;
import com.collabhub.workspace.api.InviteMemberRequest;
import com.collabhub.workspace.api.WorkspaceInvitationView;
import com.collabhub.workspace.api.WorkspaceMemberView;
import com.collabhub.workspace.internal.mapper.WorkspaceInvitationMapper;
import com.collabhub.workspace.internal.mapper.WorkspaceMapper;
import com.collabhub.workspace.internal.mapper.WorkspaceMemberMapper;
import com.collabhub.workspace.internal.repository.WorkspaceInvitationRepository;
import com.collabhub.workspace.internal.repository.WorkspaceRepository;
import com.collabhub.workspace.internal.security.WorkspaceInvitationTokenFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M2-14 空间邀请规则：邀请者验证、七天有效期、一次性消费和邮箱绑定。
 *
 * @date 2026-12-22 11:15
 */
class WorkspaceInvitationServiceTest {

    private static final Pattern TOKEN = Pattern.compile("[?&]token=([A-Za-z0-9_-]{43})");

    private final FakeWorkspaceRepository workspaces = new FakeWorkspaceRepository();
    private final FakeInvitationRepository invitations = new FakeInvitationRepository();
    private final FakeIdentityPort identity = new FakeIdentityPort();
    private final WorkspaceInvitationTokenFactory tokenFactory = new WorkspaceInvitationTokenFactory();
    private final List<MailMessage> mail = new ArrayList<>();
    private WorkspaceInvitationService service;

    @BeforeEach
    void setUp() {
        service = new WorkspaceInvitationService(workspaces, invitations, identity, tokenFactory,
                new WorkspaceInvitationDeliveryService(invitations, mail::add,
                        "http://localhost:5173/accept-invitation"));
        identity.verifiedIds.add(1L);
    }

    @AfterEach
    void clearContext() {
        WorkspaceContextHolder.clear();
    }

    @Test
    void verifiedOwnerCreatesSevenDayInvitationAndStoresOnlyTokenHash() {
        selectWorkspace("OWNER");

        var result = service.invite(1L, new InviteMemberRequest(" New@Example.com ", "MEMBER"));

        assertThat(result.created()).isTrue();
        WorkspaceInvitationView view = result.invitation();
        assertThat(view.email()).isEqualTo("new@example.com");
        assertThat(view.role()).isEqualTo("MEMBER");
        assertThat(view.status()).isEqualTo("PENDING");
        assertThat(Duration.between(view.createdAt(), view.expiresAt())).isEqualTo(Duration.ofDays(7));
        assertThat(mail).hasSize(1);
        String rawToken = rawToken(mail.getFirst().text());
        assertThat(invitations.byHash).containsKey(WorkspaceInvitationTokenFactory.hash(rawToken));
        assertThat(invitations.byId.values()).allSatisfy(token -> {
            assertThat(token.tokenHash()).isNotEqualTo(rawToken);
            assertThat(token.tokenHash()).hasSize(64);
        });
    }

    @Test
    void duplicatePendingInvitationReturnsOriginalWithoutSendingAgain() {
        selectWorkspace("ADMIN");
        var first = service.invite(1L, new InviteMemberRequest("new@example.com", "GUEST"));
        mail.clear();

        var duplicate = service.invite(1L, new InviteMemberRequest("NEW@example.com", "MEMBER"));

        assertThat(duplicate.created()).isFalse();
        assertThat(duplicate.invitation().id()).isEqualTo(first.invitation().id());
        assertThat(duplicate.invitation().role()).isEqualTo("GUEST");
        assertThat(mail).isEmpty();
        assertThat(invitations.byId).hasSize(1);
    }

    @Test
    void unverifiedInviterCannotInvite() {
        selectWorkspace("OWNER");
        identity.verifiedIds.clear();

        assertThatThrownBy(() -> service.invite(1L, new InviteMemberRequest("new@example.com", "MEMBER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("EMAIL_VERIFICATION_REQUIRED");
        assertThat(invitations.byId).isEmpty();
        assertThat(mail).isEmpty();
    }

    @Test
    void memberCannotInvite() {
        selectWorkspace("MEMBER");

        assertThatThrownBy(() -> service.invite(1L, new InviteMemberRequest("new@example.com", "MEMBER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_INVITATION_FORBIDDEN");
        assertThat(invitations.byId).isEmpty();
    }

    @Test
    void verifiedRecipientAcceptsOnceAndBecomesMember() {
        selectWorkspace("OWNER");
        service.invite(1L, new InviteMemberRequest("new@example.com", "MEMBER"));
        String rawToken = rawToken(mail.getFirst().text());
        identity.verifiedByEmail.put("new@example.com", 2L);

        WorkspaceMemberView member = service.accept(2L, new AcceptInvitationRequest(rawToken));

        assertThat(member.workspaceId()).isEqualTo(7L);
        assertThat(member.userId()).isEqualTo(2L);
        assertThat(member.role()).isEqualTo("MEMBER");
        assertThat(workspaces.active).containsKey(2L);
        assertThatThrownBy(() -> service.accept(2L, new AcceptInvitationRequest(rawToken)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_INVITATION_INVALID");
    }

    @Test
    void expiredAndUnverifiedInvitationsCannotBeAccepted() {
        WorkspaceInvitationTokenFactory.IssuedToken expired = tokenFactory.issue();
        Instant now = Instant.now();
        invitations.insert(7L, "new@example.com", "MEMBER", expired.tokenHash(), 1L,
                now.minusSeconds(1), now.minus(Duration.ofDays(8)));

        assertThatThrownBy(() -> service.accept(2L, new AcceptInvitationRequest(expired.rawToken())))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_INVITATION_INVALID");

        WorkspaceInvitationTokenFactory.IssuedToken unverified = tokenFactory.issue();
        invitations.insert(7L, "pending@example.com", "MEMBER", unverified.tokenHash(), 1L,
                now.plus(Duration.ofDays(7)), now);
        assertThatThrownBy(() -> service.accept(2L, new AcceptInvitationRequest(unverified.rawToken())))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("EMAIL_VERIFICATION_REQUIRED");
        assertThat(workspaces.active).isEmpty();
    }

    @Test
    void invitationCannotBeAcceptedByAnotherVerifiedAccount() {
        selectWorkspace("OWNER");
        service.invite(1L, new InviteMemberRequest("new@example.com", "MEMBER"));
        String rawToken = rawToken(mail.getFirst().text());
        identity.verifiedByEmail.put("new@example.com", 2L);

        assertThatThrownBy(() -> service.accept(3L, new AcceptInvitationRequest(rawToken)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("INVITATION_EMAIL_MISMATCH");
        assertThat(workspaces.active).doesNotContainKey(3L);
    }

    private void selectWorkspace(String role) {
        WorkspaceContextHolder.set(new WorkspaceContext(7L, role));
        Instant now = Instant.now();
        workspaces.active.put(1L, new WorkspaceMemberView(7L, 1L, role, now, now));
    }

    @Test
    void smtpFailureRevokesInvitationSoSameRequestCanRetry() {
        WorkspaceInvitationDeliveryService failedDelivery = new WorkspaceInvitationDeliveryService(invitations,
                message -> { throw new IllegalStateException("SMTP unavailable"); },
                "http://localhost:5173/accept-invitation");
        WorkspaceInvitationService failingDelivery = new WorkspaceInvitationService(workspaces, invitations, identity,
                tokenFactory, failedDelivery);
        selectWorkspace("OWNER");

        var result = failingDelivery.invite(1L, new InviteMemberRequest("new@example.com", "MEMBER"));

        assertThat(result.created()).isTrue();
        assertThat(invitations.byId.get(result.invitation().id()).revokedAt()).isNotNull();
        assertThat(invitations.findPending(7L, "new@example.com", Instant.now())).isEmpty();
    }

    @Test
    void unavailableWorkspaceReturns404WithoutCreatingInvitation() {
        WorkspaceContextHolder.set(new WorkspaceContext(99L, "OWNER"));

        assertThatThrownBy(() -> service.invite(1L, new InviteMemberRequest("new@example.com", "MEMBER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_NOT_FOUND");
        assertThat(invitations.byId).isEmpty();
    }
    private static String rawToken(String text) {
        Matcher matcher = TOKEN.matcher(text);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static final class FakeIdentityPort implements IdentityPort {
        private final List<Long> verifiedIds = new ArrayList<>();
        private final Map<String, Long> verifiedByEmail = new HashMap<>();

        @Override
        public boolean isVerified(long userId) {
            return verifiedIds.contains(userId);
        }

        @Override
        public Optional<Long> findVerifiedUserId(String email) {
            return Optional.ofNullable(verifiedByEmail.get(email));
        }
    }

    /** 只保留本组测试需要的成员语义，避免 Mockito 在 JDK 25 上附加代理。 */
    private static final class FakeWorkspaceRepository extends WorkspaceRepository {
        private final Map<Long, WorkspaceMemberView> active = new HashMap<>();

        private FakeWorkspaceRepository() {
            super(proxy(WorkspaceMapper.class), proxy(WorkspaceMemberMapper.class));
        }

        @Override
        public boolean lockActiveById(long workspaceId) {
            return workspaceId == 7L;
        }

        @Override
        public Optional<WorkspaceMemberView> findActiveMemberForUpdate(long workspaceId, long userId) {
            return Optional.ofNullable(active.get(userId));
        }

        @Override
        public WorkspaceMemberView upsertMember(long workspaceId, long userId, String role, Instant now) {
            WorkspaceMemberView view = new WorkspaceMemberView(workspaceId, userId, role, now, now);
            active.put(userId, view);
            return view;
        }
    }

    private static final class FakeInvitationRepository extends WorkspaceInvitationRepository {
        private final Map<Long, WorkspaceInvitationSnapshot> byId = new HashMap<>();
        private final Map<String, Long> byHash = new HashMap<>();
        private long nextId = 1L;

        private FakeInvitationRepository() {
            super(proxy(WorkspaceInvitationMapper.class));
        }

        @Override
        public Optional<WorkspaceInvitationSnapshot> findPending(long workspaceId, String email, Instant now) {
            return byId.values().stream()
                    .filter(item -> item.workspaceId() == workspaceId && item.email().equals(email)
                            && item.acceptedAt() == null && item.revokedAt() == null && item.expiresAt().isAfter(now))
                    .findFirst();
        }

        @Override
        public WorkspaceInvitationSnapshot insert(long workspaceId, String email, String role, String tokenHash,
                                                   long invitedBy, Instant expiresAt, Instant now) {
            WorkspaceInvitationSnapshot item = new WorkspaceInvitationSnapshot(nextId++, workspaceId, email, role,
                    tokenHash, invitedBy, expiresAt, null, null, now, now);
            byId.put(item.id(), item);
            byHash.put(tokenHash, item.id());
            return item;
        }

        @Override
        public Optional<WorkspaceInvitationSnapshot> findByHashForUpdate(String tokenHash) {
            return Optional.ofNullable(byHash.get(tokenHash)).map(byId::get);
        }

        @Override
        public boolean consume(long id, Instant now) {
            WorkspaceInvitationSnapshot old = byId.get(id);
            if (old == null || old.acceptedAt() != null || old.revokedAt() != null || !old.expiresAt().isAfter(now)) {
                return false;
            }
            byId.put(id, new WorkspaceInvitationSnapshot(old.id(), old.workspaceId(), old.email(), old.role(),
                    old.tokenHash(), old.invitedBy(), old.expiresAt(), now, old.revokedAt(), old.createdAt(), now));
            return true;
        }

        @Override
        public void revoke(long id, Instant now) {
            WorkspaceInvitationSnapshot old = byId.get(id);
            byId.put(id, new WorkspaceInvitationSnapshot(old.id(), old.workspaceId(), old.email(), old.role(),
                    old.tokenHash(), old.invitedBy(), old.expiresAt(), old.acceptedAt(), now, old.createdAt(), now));
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> { throw new UnsupportedOperationException(); });
    }
}
