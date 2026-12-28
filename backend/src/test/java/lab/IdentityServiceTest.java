package lab;

import java.io.IOException;
import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IdentityServiceTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final Auth auth = new Auth(db, request);
    private final Auth.User student = new Auth.User(203, "S201", "林晓禾", "STUDENT", true, true);
    private final Auth.User admin = new Auth.User(202, "admin", "实验室管理员", "ADMIN", false, true);
    private Roster roster;
    private IdentityService identities;

    @BeforeEach
    void setUp() throws IOException {
        roster = new Roster();
        identities = new IdentityService(db, roster);
    }

    @Test
    void rosterUsesExactMatchAndNeverGrantsAdmin() {
        roster.check("S201", "林晓禾", "STUDENT");
        roster.check("T002", "顾云青", "TEACHER");
        assertThrows(Problem.class, () -> roster.check("S201", "林晓禾", "ADMIN"));
        assertThrows(Problem.class, () -> roster.check("S201", "顾云青", "TEACHER"));
        assertThrows(Problem.class, () -> roster.check("T2", "顾云青", "TEACHER"));
        assertThrows(Problem.class, () -> roster.check("admin", "管理员", "ADMIN"));
        assertThrows(Problem.class, () -> identities.register(
                new IdentityService.Registration("S201", "林晓禾", "STUDENT", "tooShort".substring(1))));
        verifyNoInteractions(db);
    }

    @Test
    void passwordLimitIncludesUtf8ByteLength() {
        assertFalse(IdentityService.validPassword(null));
        assertFalse(IdentityService.validPassword("          "));
        assertFalse(IdentityService.validPassword("1234567"));
        assertTrue(IdentityService.validPassword("12345678"));
        assertTrue(IdentityService.validPassword("a".repeat(64)));
        assertFalse(IdentityService.validPassword("a".repeat(65)));
        assertTrue(IdentityService.validPassword("实".repeat(24)));
        assertFalse(IdentityService.validPassword("实".repeat(25)));
    }

    @Test
    void registrationSavesHashOnlyAndRejectsDuplicates() {
        var input = new IdentityService.Registration(" S201 ", "林晓禾", "STUDENT", "Test@4567");
        when(db.queryForObject(Auth.FIELDS + " WHERE username=?", Auth.USER, "S201")).thenReturn(student);
        var controller = new IdentityApi(auth, identities);
        assertEquals(student, controller.register(input));
        var hash = ArgumentCaptor.forClass(String.class);
        verify(db).update(startsWith("INSERT INTO account"), eq("S201"), eq("林晓禾"),
                eq("STUDENT"), hash.capture());
        assertNotEquals(input.password(), hash.getValue());
        assertTrue(new BCryptPasswordEncoder().matches(input.password(), hash.getValue()));
        when(db.update(startsWith("INSERT INTO account"), anyString(), anyString(),
                anyString(), anyString())).thenThrow(new DuplicateKeyException("duplicate"));
        assertEquals(409, assertThrows(Problem.class, () -> identities.register(input)).status);
        controller.logout();
        assertThrows(Problem.class, controller::me);
    }

    @Test
    @SuppressWarnings("unchecked")
    void signInRejectsBadPasswordAndInactiveAccount() throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(203L);
        when(row.getString("username")).thenReturn("S201");
        when(row.getString("name")).thenReturn("林晓禾");
        when(row.getString("role")).thenReturn("STUDENT");
        when(row.getBoolean("can_book")).thenReturn(true);
        when(row.getBoolean("enabled")).thenReturn(true);
        when(row.getString("password_hash")).thenReturn(new BCryptPasswordEncoder().encode("Test@4567"));
        doAnswer(call -> {
            RowMapper<?> mapper = call.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        }).when(db).query(contains("password_hash"), any(RowMapper.class), eq("S201"));
        var valid = new IdentityService.Credentials("S201", "Test@4567");
        var api = new IdentityApi(auth, identities);
        assertEquals(student, api.login(valid));
        assertEquals(401, assertThrows(Problem.class, () -> api.login(
                new IdentityService.Credentials("S201", "Other@4567"))).status);
        when(row.getBoolean("enabled")).thenReturn(false);
        assertEquals(401, assertThrows(Problem.class, () -> api.login(valid)).status);
        assertEquals(401, assertThrows(Problem.class, () -> api.login(
                new IdentityService.Credentials("missing", "Test@4567"))).status);
    }

    @Test
    void nextRequestReadsCurrentGrantsAndLogoutInvalidatesSession() {
        assertEquals(401, assertThrows(Problem.class, auth::current).status);
        when(db.query(Auth.FIELDS + " WHERE id=?", Auth.USER, student.id())).thenReturn(List.of(student));
        auth.login(student);
        assertEquals(student, auth.member());
        assertEquals(403, assertThrows(Problem.class, auth::admin).status);
        var disabled = new Auth.User(203, "S201", "林晓禾", "STUDENT", false, false);
        when(db.query(Auth.FIELDS + " WHERE id=?", Auth.USER, student.id())).thenReturn(List.of(disabled));
        assertEquals(401, assertThrows(Problem.class, auth::current).status);
        assertNull(request.getSession(false));
        auth.login(admin);
        when(db.query(Auth.FIELDS + " WHERE id=?", Auth.USER, admin.id())).thenReturn(List.of(admin));
        assertEquals(admin, auth.admin());
        assertEquals(403, assertThrows(Problem.class, auth::member).status);
        auth.logout();
        assertNull(request.getSession(false));
    }

    @Test
    void permissionChangeIsAuditedAndDoesNotDeleteUser() {
        when(db.query(Auth.FIELDS + " WHERE id=? FOR UPDATE", Auth.USER, student.id()))
                .thenReturn(List.of(student));
        when(db.query(Auth.FIELDS + " WHERE id=? FOR UPDATE", Auth.USER, admin.id()))
                .thenReturn(List.of(admin));
        var change = new IdentityService.Change(null, null, true, false);
        var result = identities.update(admin.id(), student.id(), change);
        assertFalse(result.can_book());
        assertTrue(result.enabled());
        verify(db).update(startsWith("INSERT INTO audit_log"), eq(admin.id()), eq(student.id()),
                contains("预约=true→false"));
        assertEquals(student, identities.update(admin.id(), student.id(),
                new IdentityService.Change(null, null, true, true)));
        assertEquals(403, assertThrows(Problem.class,
                () -> identities.update(admin.id(), admin.id(), change)).status);
        assertEquals(404, assertThrows(Problem.class,
                () -> identities.update(admin.id(), 99999, change)).status);
        var promote = new IdentityService.Change(null, "ADMIN", true, true);
        assertEquals(400, assertThrows(Problem.class,
                () -> identities.update(admin.id(), student.id(), promote)).status);
    }
}
