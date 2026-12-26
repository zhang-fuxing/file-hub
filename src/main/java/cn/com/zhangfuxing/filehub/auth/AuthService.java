package cn.com.zhangfuxing.filehub.auth;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.ConflictException;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.exception.ResourceNotFoundException;
import cn.com.zhangfuxing.filehub.exception.UnauthorizedException;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final Pattern USERNAME_PATTERN = Pattern.compile("[A-Za-z0-9_.-]{2,64}");
    private static final String BEARER_PREFIX = "Bearer ";
    public static final String COOKIE_NAME = "FILE_HUB_SESSION";
    public static final String KEY_ALGORITHM = "EC-P256-SHA256";
    public static final String KEY_SIGNATURE_ALGORITHM = "SHA256withECDSA";
    public static final String KEY_LOGIN_DOMAIN = "file-hub-key-login-v1";
    private static final Duration KEY_CHALLENGE_TTL = Duration.ofSeconds(120);
    private static final int MAX_PENDING_KEY_CHALLENGES = 5;
    private static final int MAX_KEYS_PER_USER = 20;
    private static final int MAX_KEY_NAME_LENGTH = 64;

    private final FileHubProperties properties;
    private final AuthStore store;
    private final RootPathRegistry rootPathRegistry;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, PendingKeyChallenge> keyChallenges = new ConcurrentHashMap<>();

    public AuthService(FileHubProperties properties,
                       ObjectProvider<AuthStore> storeProvider,
                       RootPathRegistry rootPathRegistry,
                       Clock clock) {
        this.properties = properties;
        this.store = properties.getAuth().isEnabled() ? storeProvider.getIfAvailable() : null;
        this.rootPathRegistry = rootPathRegistry;
        this.clock = clock;
        if (properties.getAuth().isEnabled() && this.store == null) {
            throw new IllegalStateException("认证已开启但 AuthStore 未初始化");
        }
    }

    @PostConstruct
    void bootstrap() {
        if (!properties.getAuth().isEnabled()) {
            return;
        }
        if (store.countUsers() > 0) {
            return;
        }
        String username = properties.getAuth().getBootstrapAdminUsername();
        String password = properties.getAuth().getBootstrapAdminPassword();
        validateUsername(username);
        validatePassword(password);
        long now = clock.millis();
        store.insertUser(username.trim(), "管理员", PasswordHasher.hash(password),
                AuthUser.ROLE_ADMIN, true, false, now);
        log.info("已创建初始管理员账号: {}", username.trim());
    }

    public boolean isEnabled() {
        return properties.getAuth().isEnabled();
    }

    private AuthStore requireStore() {
        if (!isEnabled() || store == null) {
            throw new ForbiddenException("认证功能未开启");
        }
        return store;
    }

    public AuthUser currentUser() {
        if (!isEnabled()) {
            return AuthUser.anonymousAdmin();
        }
        ServletRequestAttributes attributes = currentRequestAttributes();
        if (attributes != null) {
            Object attr = attributes.getRequest().getAttribute(AuthFilter.USER_ATTRIBUTE);
            if (attr instanceof AuthUser user) {
                return user;
            }
        }
        throw new UnauthorizedException("请先登录");
    }

    public UserView currentUserView() {
        return toView(currentUser());
    }

    public Optional<UserView> findUserView(long userId) {
        return requireStore().findUserById(userId).map(this::toView);
    }

    public AuthStatus status(HttpServletRequest request) {
        if (!isEnabled()) {
            return new AuthStatus(false, false, null);
        }
        Optional<AuthUser> user = resolveUser(request);
        return new AuthStatus(true, user.isPresent(), user.map(this::toView).orElse(null));
    }

    public Optional<AuthUser> optionalUser(HttpServletRequest request) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        Object attr = request.getAttribute(AuthFilter.USER_ATTRIBUTE);
        if (attr instanceof AuthUser user) {
            return Optional.of(user);
        }
        return resolveUser(request);
    }

    public Optional<AuthUser> resolveUser(HttpServletRequest request) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        String token = extractToken(request);
        if (!StringUtils.hasText(token)) {
            return Optional.empty();
        }
        return requireStore().findUserBySessionHash(tokenHash(token), clock.millis());
    }

    public String extractToken(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            String token = authorization.substring(BEARER_PREFIX.length()).trim();
            if (!token.isEmpty()) {
                return token;
            }
        }
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_NAME.equals(cookie.getName()) && StringUtils.hasText(cookie.getValue())) {
                    return cookie.getValue();
                }
            }
        }
        // 桌面端本机图片加载器 / VLC 播放器无法统一注入 Authorization 请求头，
        // 仅对只读媒体端点允许通过 access_token 查询参数携带登录 Token。
        if ("GET".equalsIgnoreCase(request.getMethod()) && isMediaReadPath(request)) {
            String queryToken = request.getParameter("access_token");
            if (StringUtils.hasText(queryToken)) {
                return queryToken.trim();
            }
        }
        return null;
    }

    private static boolean isMediaReadPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String path = uri;
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            path = uri.substring(contextPath.length());
        }
        return path.equals("/api/admin/files/content") || path.equals("/api/admin/files/thumbnail");
    }

    public LoginResult login(String usernameInput, String password) {
        AuthStore authStore = requireStore();
        String username = usernameInput == null ? "" : usernameInput.trim();
        if (!StringUtils.hasText(username) || password == null || password.isEmpty()) {
            throw new UnauthorizedException("用户名或密码错误");
        }
        AuthStore.UserRow row = authStore.findUserByUsername(username).orElse(null);
        if (row == null || !PasswordHasher.verify(password, row.passwordHash())) {
            throw new UnauthorizedException("用户名或密码错误");
        }
        if (!row.enabled()) {
            throw new ForbiddenException("账号已被禁用");
        }
        return issueSession(authStore, row, clock.millis(), "PASSWORD", null);
    }

    private LoginResult issueSession(AuthStore authStore, AuthStore.UserRow row, long now,
                                     String authMethod, Long keyId) {
        authStore.deleteExpiredSessions(now);
        String token = generateToken();
        Duration ttl = properties.getAuth().getSessionTtl();
        Instant expiresAt = Instant.ofEpochMilli(now + ttl.toMillis());
        authStore.insertSession(tokenHash(token), row.id(), expiresAt.toEpochMilli(), now, authMethod, keyId);
        authStore.updateLastLogin(row.id(), now);
        AuthStore.UserRow updated = authStore.findUserById(row.id()).orElse(row);
        return new LoginResult(token, expiresAt, toView(updated));
    }

    // ---------- 公钥（登录密钥）绑定与挑战登录 ----------

    public List<KeyView> listKeys(long userId) {
        return requireStore().listUserKeys(userId).stream().map(AuthService::toKeyView).toList();
    }

    public KeyView registerKey(long userId, String nameInput, String publicKeyInput) {
        AuthStore authStore = requireStore();
        authStore.findUserById(userId).orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        if (authStore.countUserKeys(userId) >= MAX_KEYS_PER_USER) {
            throw new ConflictException("最多绑定 " + MAX_KEYS_PER_USER + " 个登录密钥");
        }
        String name = nameInput == null ? "" : nameInput.trim();
        if (name.isEmpty()) {
            name = "未命名设备";
        }
        if (name.length() > MAX_KEY_NAME_LENGTH) {
            throw new InvalidDownloadRequestException("密钥名称不能超过 " + MAX_KEY_NAME_LENGTH + " 个字符");
        }
        ParsedPublicKey parsed = parsePublicKey(publicKeyInput);
        if (authStore.findUserKeyByFingerprint(parsed.fingerprint()).isPresent()) {
            throw new ConflictException("该登录密钥已绑定");
        }
        long id = authStore.insertUserKey(userId, name, KEY_ALGORITHM, parsed.canonicalBase64(),
                parsed.fingerprint(), clock.millis());
        return authStore.findUserKeyById(id).map(AuthService::toKeyView)
                .orElseThrow(() -> new ResourceNotFoundException("登录密钥不存在"));
    }

    public void deleteKey(long userId, long keyId) {
        AuthStore authStore = requireStore();
        if (!authStore.deleteUserKey(userId, keyId)) {
            throw new ResourceNotFoundException("登录密钥不存在");
        }
    }

    public int clearUserKeys(long userId) {
        AuthStore authStore = requireStore();
        authStore.findUserById(userId).orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        return authStore.deleteUserKeysForUser(userId);
    }

    /**
     * 生成一次性登录挑战。用户名或密钥不存在时也返回随机挑战，避免被用来探测账号是否存在；
     * 真正的校验在 loginWithKey 中完成。
     */
    public KeyChallengeView createKeyChallenge(String usernameInput, Long keyId) {
        requireStore();
        String username = usernameInput == null ? "" : usernameInput.trim();
        if (!StringUtils.hasText(username) || keyId == null) {
            throw new InvalidDownloadRequestException("用户名和 keyId 不能为空");
        }
        long now = clock.millis();
        cleanupKeyChallenges(now);
        enforceChallengeLimit(username, now);
        byte[] idBytes = new byte[18];
        byte[] challengeBytes = new byte[32];
        secureRandom.nextBytes(idBytes);
        secureRandom.nextBytes(challengeBytes);
        String challengeId = Base64.getUrlEncoder().withoutPadding().encodeToString(idBytes);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(challengeBytes);
        long expiresAt = now + KEY_CHALLENGE_TTL.toMillis();
        keyChallenges.put(challengeId,
                new PendingKeyChallenge(challengeId, username, keyId, challenge, expiresAt));
        return new KeyChallengeView(challengeId, challenge, Instant.ofEpochMilli(expiresAt));
    }

    public LoginResult loginWithKey(String usernameInput, Long keyId, String challengeId, String signatureInput) {
        AuthStore authStore = requireStore();
        String username = usernameInput == null ? "" : usernameInput.trim();
        if (!StringUtils.hasText(username) || keyId == null || !StringUtils.hasText(challengeId)
                || !StringUtils.hasText(signatureInput)) {
            throw new UnauthorizedException("用户名或密钥无效");
        }
        PendingKeyChallenge pending = keyChallenges.remove(challengeId.trim());
        long now = clock.millis();
        if (pending == null || pending.expiresAt() <= now
                || pending.keyId() != keyId
                || !pending.username().equalsIgnoreCase(username)) {
            throw new UnauthorizedException("登录挑战已失效，请重试");
        }
        AuthStore.UserRow row = authStore.findUserByUsername(username).orElse(null);
        if (row == null) {
            throw new UnauthorizedException("用户名或密钥无效");
        }
        AuthStore.UserKeyRow key = authStore.findUserKeyForUser(keyId, row.id()).orElse(null);
        if (key == null || !KEY_ALGORITHM.equals(key.algorithm())
                || !verifyKeySignature(key.publicKey(), pending.challengeId(), pending.challenge(), signatureInput)) {
            throw new UnauthorizedException("用户名或密钥无效");
        }
        if (!row.enabled()) {
            throw new ForbiddenException("账号已被禁用");
        }
        authStore.updateUserKeyLastUsed(key.id(), now);
        return issueSession(authStore, row, now, "KEY", key.id());
    }

    public static byte[] keyLoginPayload(String challengeId, String challenge) {
        return (KEY_LOGIN_DOMAIN + "\n" + challengeId + "\n" + challenge).getBytes(StandardCharsets.UTF_8);
    }

    private void cleanupKeyChallenges(long now) {
        keyChallenges.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
    }

    private void enforceChallengeLimit(String username, long now) {
        List<Map.Entry<String, PendingKeyChallenge>> pending = keyChallenges.entrySet().stream()
                .filter(entry -> entry.getValue().expiresAt() > now
                        && entry.getValue().username().equalsIgnoreCase(username))
                .sorted(Comparator.comparingLong(entry -> entry.getValue().expiresAt()))
                .toList();
        for (int i = 0; i <= pending.size() - MAX_PENDING_KEY_CHALLENGES; i++) {
            keyChallenges.remove(pending.get(i).getKey());
        }
    }

    private ParsedPublicKey parsePublicKey(String publicKeyInput) {
        String normalized = publicKeyInput == null ? "" : publicKeyInput.trim();
        if (normalized.isEmpty() || normalized.length() > 4096) {
            throw new InvalidDownloadRequestException("公钥格式不正确");
        }
        try {
            byte[] der = Base64.getDecoder().decode(normalized);
            PublicKey publicKey = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
            if (!(publicKey instanceof ECPublicKey ecPublicKey) || !isP256(ecPublicKey)) {
                throw new InvalidDownloadRequestException("仅支持 ECDSA P-256 公钥");
            }
            byte[] encoded = publicKey.getEncoded();
            String canonical = Base64.getEncoder().encodeToString(encoded);
            String fingerprint = sha256Hex(encoded);
            return new ParsedPublicKey(canonical, fingerprint);
        } catch (InvalidDownloadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new InvalidDownloadRequestException("公钥格式不正确");
        }
    }

    private static boolean isP256(ECPublicKey publicKey) {
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec expected = parameters.getParameterSpec(ECParameterSpec.class);
            ECParameterSpec actual = publicKey.getParams();
            return actual != null
                    && expected.getOrder().equals(actual.getOrder())
                    && expected.getCofactor() == actual.getCofactor()
                    && expected.getGenerator().equals(actual.getGenerator())
                    && expected.getCurve().equals(actual.getCurve());
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean verifyKeySignature(String publicKeyBase64, String challengeId, String challenge,
                                              String signatureBase64) {
        try {
            PublicKey publicKey = KeyFactory.getInstance("EC")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64)));
            Signature verifier = Signature.getInstance(KEY_SIGNATURE_ALGORITHM);
            verifier.initVerify(publicKey);
            verifier.update(keyLoginPayload(challengeId, challenge));
            return verifier.verify(Base64.getDecoder().decode(signatureBase64.trim()));
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 计算失败", e);
        }
    }

    private static KeyView toKeyView(AuthStore.UserKeyRow row) {
        return new KeyView(row.id(), row.name(), row.algorithm(), row.fingerprint(),
                row.createdAt(), row.lastUsedAt());
    }

    public void logout(HttpServletRequest request) {
        if (!isEnabled()) {
            return;
        }
        String token = extractToken(request);
        if (StringUtils.hasText(token)) {
            requireStore().deleteSession(tokenHash(token));
        }
    }

    public void changePassword(long userId, String currentPassword, String newPassword) {
        AuthStore authStore = requireStore();
        AuthStore.UserRow row = authStore.findUserById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        if (!PasswordHasher.verify(currentPassword, row.passwordHash())) {
            throw new InvalidDownloadRequestException("当前密码不正确");
        }
        validatePassword(newPassword);
        authStore.updatePassword(userId, PasswordHasher.hash(newPassword));
    }

    public List<UserView> listUsers() {
        return requireStore().listUsers().stream().map(this::toView).toList();
    }

    public UserView createUser(String usernameInput, String displayNameInput, String password,
                               String roleInput, Boolean enabledInput, Map<String, ? extends Collection<String>> permissions) {
        return createUser(usernameInput, displayNameInput, password, roleInput, enabledInput, permissions, null);
    }

    public UserView createUser(String usernameInput, String displayNameInput, String password,
                               String roleInput, Boolean enabledInput,
                               Map<String, ? extends Collection<String>> permissions,
                               List<PathPermissionInput> pathPermissions) {
        AuthStore authStore = requireStore();
        String username = usernameInput == null ? "" : usernameInput.trim();
        validateUsername(username);
        validatePassword(password);
        if (authStore.findUserByUsername(username).isPresent()) {
            throw new ConflictException("用户名已存在: " + username);
        }
        String displayName = StringUtils.hasText(displayNameInput) ? displayNameInput.trim() : username;
        String role = normalizeRole(roleInput);
        boolean enabled = enabledInput == null || enabledInput;
        long now = clock.millis();
        long id = authStore.insertUser(username, displayName, PasswordHasher.hash(password), role,
                enabled, false, now);
        authStore.replaceRootPermissions(id, validatePermissions(permissions));
        Map<String, Map<String, Integer>> validatedPaths = validatePathPermissions(pathPermissions);
        if (!validatedPaths.isEmpty()) {
            authStore.replacePathPermissions(id, validatedPaths);
        }
        return authStore.findUserById(id).map(this::toView)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
    }

    public UserView updateUser(long actorId, long userId, String displayNameInput, String roleInput, Boolean enabledInput) {
        AuthStore authStore = requireStore();
        AuthStore.UserRow row = authStore.findUserById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        String displayName = StringUtils.hasText(displayNameInput) ? displayNameInput.trim() : row.username();
        String role = roleInput == null ? row.role() : normalizeRole(roleInput);
        boolean enabled = enabledInput == null ? row.enabled() : enabledInput;
        if (actorId == userId && (!enabled || !AuthUser.ROLE_ADMIN.equals(role))) {
            throw new ConflictException("不能禁用或降级当前登录用户");
        }
        boolean removingActiveAdmin = AuthUser.ROLE_ADMIN.equalsIgnoreCase(row.role()) && row.enabled()
                && (!AuthUser.ROLE_ADMIN.equals(role) || !enabled);
        if (removingActiveAdmin && authStore.countEnabledAdmins() <= 1) {
            throw new ConflictException("至少需要保留一个启用的管理员");
        }
        authStore.updateUser(userId, displayName, role, enabled);
        if (!enabled) {
            authStore.deleteSessionsForUser(userId);
        }
        return authStore.findUserById(userId).map(this::toView)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
    }

    public void resetPassword(long userId, String newPassword) {
        AuthStore authStore = requireStore();
        authStore.findUserById(userId).orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        validatePassword(newPassword);
        authStore.updatePassword(userId, PasswordHasher.hash(newPassword));
        authStore.deleteSessionsForUser(userId);
    }

    public void deleteUser(long actorId, long userId) {
        AuthStore authStore = requireStore();
        AuthStore.UserRow row = authStore.findUserById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        if (actorId == userId) {
            throw new ConflictException("不能删除当前登录用户");
        }
        if (AuthUser.ROLE_ADMIN.equalsIgnoreCase(row.role()) && row.enabled()
                && authStore.countEnabledAdmins() <= 1) {
            throw new ConflictException("至少需要保留一个启用的管理员");
        }
        authStore.deleteUser(userId);
    }

    public UserView setPermissions(long userId, Map<String, ? extends Collection<String>> permissions) {
        return setPermissions(userId, permissions, null);
    }

    /**
     * 更新用户权限；pathPermissions 为 null 时保留原有子目录规则，否则整体替换。
     */
    public UserView setPermissions(long userId, Map<String, ? extends Collection<String>> permissions,
                                   List<PathPermissionInput> pathPermissions) {
        AuthStore authStore = requireStore();
        authStore.findUserById(userId).orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        Map<String, Integer> validated = validatePermissions(permissions);
        authStore.replaceRootPermissions(userId, validated);
        if (pathPermissions != null) {
            authStore.replacePathPermissions(userId, validatePathPermissions(pathPermissions));
        }
        return authStore.findUserById(userId).map(this::toView)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
    }

    /**
     * 校验并规范化子目录权限规则（同一 root+path 只保留最后一条；permissions 为空表示显式无权限）。
     */
    private Map<String, Map<String, Integer>> validatePathPermissions(List<PathPermissionInput> inputs) {
        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        if (inputs == null || inputs.isEmpty()) {
            return result;
        }
        Set<String> knownRoots = Set.copyOf(rootPathRegistry.rootNames());
        for (PathPermissionInput input : inputs) {
            if (input == null) {
                continue;
            }
            String rootName = input.root() == null ? "" : input.root().trim();
            if (rootName.isEmpty() || !knownRoots.contains(rootName)) {
                throw new InvalidDownloadRequestException("共享目录不存在: " + rootName);
            }
            String rawPath = input.path() == null ? "" : input.path().trim();
            if (rawPath.isEmpty()) {
                throw new InvalidDownloadRequestException("子目录规则路径不能为空");
            }
            String normalizedPath = AuthUser.normalizePath(rawPath);
            if (normalizedPath.isEmpty() || normalizedPath.length() > 1024) {
                throw new InvalidDownloadRequestException("子目录规则路径不合法: " + rawPath);
            }
            for (String segment : normalizedPath.split("/")) {
                if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                    throw new InvalidDownloadRequestException("子目录规则路径不合法: " + rawPath);
                }
            }
            int mask;
            try {
                mask = RootPermission.parseNames(input.permissions());
            } catch (IllegalArgumentException e) {
                throw new InvalidDownloadRequestException(e.getMessage());
            }
            result.computeIfAbsent(rootName, key -> new LinkedHashMap<>()).put(normalizedPath, mask);
        }
        return result;
    }

    public void removeRootPermissions(String rootName) {
        if (!isEnabled() || store == null || !StringUtils.hasText(rootName)) {
            return;
        }
        store.deleteRootPermissions(rootName.trim());
    }

    private Map<String, Integer> validatePermissions(Map<String, ? extends Collection<String>> permissions) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (permissions == null) {
            return result;
        }
        Set<String> knownRoots = Set.copyOf(rootPathRegistry.rootNames());
        for (Map.Entry<String, ? extends Collection<String>> entry : permissions.entrySet()) {
            String rootName = entry.getKey() == null ? "" : entry.getKey().trim();
            if (rootName.isEmpty()) {
                continue;
            }
            if (!knownRoots.contains(rootName)) {
                throw new InvalidDownloadRequestException("共享目录不存在: " + rootName);
            }
            int mask;
            try {
                mask = RootPermission.parseNames(entry.getValue());
            } catch (IllegalArgumentException e) {
                throw new InvalidDownloadRequestException(e.getMessage());
            }
            if (mask != 0) {
                result.put(rootName, mask);
            }
        }
        return result;
    }

    private void validateUsername(String username) {
        if (username == null || !USERNAME_PATTERN.matcher(username.trim()).matches()) {
            throw new InvalidDownloadRequestException("用户名需为 2-64 位字母、数字、下划线、点或短横线");
        }
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 4 || password.length() > 128) {
            throw new InvalidDownloadRequestException("密码长度需在 4 到 128 位之间");
        }
    }

    private static String normalizeRole(String roleInput) {
        String role = roleInput == null ? AuthUser.ROLE_USER : roleInput.trim().toUpperCase(Locale.ROOT);
        if (!AuthUser.ROLE_ADMIN.equals(role) && !AuthUser.ROLE_USER.equals(role)) {
            throw new InvalidDownloadRequestException("角色仅支持 ADMIN 或 USER");
        }
        return role;
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String tokenHash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Token 哈希计算失败", e);
        }
    }

    private UserView toView(AuthUser user) {
        Map<String, List<String>> permissions = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : user.rootPermissions().entrySet()) {
            permissions.put(entry.getKey(), RootPermission.names(entry.getValue()));
        }
        return new UserView(user.id(), user.username(), user.displayName(), user.role(), user.enabled(),
                user.mustChangePassword(), null, null, permissions, toPathPermissionViews(user.pathPermissions()));
    }

    private UserView toView(AuthStore.UserRow row) {
        Map<String, List<String>> permissions = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> pathPermissions = new LinkedHashMap<>();
        if (isEnabled() && store != null) {
            for (Map.Entry<String, Integer> entry : store.loadRootPermissions(row.id()).entrySet()) {
                permissions.put(entry.getKey(), RootPermission.names(entry.getValue()));
            }
            pathPermissions = store.loadPathPermissions(row.id());
        }
        return new UserView(row.id(), row.username(), row.displayName(), row.role(), row.enabled(),
                row.mustChangePassword(), row.createdAt(), row.lastLoginAt(), permissions,
                toPathPermissionViews(pathPermissions));
    }

    private static List<PathPermissionView> toPathPermissionViews(Map<String, Map<String, Integer>> rules) {
        List<PathPermissionView> views = new ArrayList<>();
        if (rules == null) {
            return views;
        }
        for (Map.Entry<String, Map<String, Integer>> rootEntry : rules.entrySet()) {
            for (Map.Entry<String, Integer> rule : rootEntry.getValue().entrySet()) {
                views.add(new PathPermissionView(rootEntry.getKey(), rule.getKey(),
                        RootPermission.names(rule.getValue())));
            }
        }
        return views;
    }

    private static ServletRequestAttributes currentRequestAttributes() {
        Object attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes servletAttrs ? servletAttrs : null;
    }

    public record UserView(
            long id,
            String username,
            String displayName,
            String role,
            boolean enabled,
            boolean mustChangePassword,
            Instant createdAt,
            Instant lastLoginAt,
            Map<String, List<String>> permissions,
            List<PathPermissionView> pathPermissions) {
    }

    public record PathPermissionView(String root, String path, List<String> permissions) {
    }

    public record PathPermissionInput(String root, String path, List<String> permissions) {
    }

    public record LoginResult(String token, Instant expiresAt, UserView user) {
    }

    public record AuthStatus(boolean enabled, boolean authenticated, UserView user) {
    }

    public record KeyView(
            long id,
            String name,
            String algorithm,
            String fingerprint,
            Instant createdAt,
            Instant lastUsedAt) {
    }

    public record KeyChallengeView(String challengeId, String challenge, Instant expiresAt) {
    }

    private record PendingKeyChallenge(String challengeId, String username, long keyId, String challenge, long expiresAt) {
    }

    private record ParsedPublicKey(String canonicalBase64, String fingerprint) {
    }
}