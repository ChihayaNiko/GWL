package local.gwl;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.security.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;
import static local.gwl.Story.check;
import static org.springframework.http.HttpStatus.*;

@Service
class Accounts {
    private static final Pattern EMAIL=Pattern.compile("[a-z0-9_+%-]+(?:[.][a-z0-9_+%-]+)*@[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:[.][a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+");
    private static final SecureRandom RANDOM=new SecureRandom();
    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder(11);
    private final String dummy=encoder.encode(token());
    private final UserRepository users;

    Accounts(UserRepository users) { this.users=users; }

    static String token() {
        byte[] bytes=new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
        } catch(NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    static String email(String value) {
        String normalized=value.strip().toLowerCase(Locale.ROOT);
        check(normalized.length()<=254 && EMAIL.matcher(normalized).matches(),"邮箱格式无效");
        return normalized;
    }

    static String password(String value) {
        check(!value.isBlank() && value.codePointCount(0,value.length())>=10 && value.getBytes(UTF_8).length<=72
                && UTF_8.newEncoder().canEncode(value) && value.indexOf(0)<0,"密码至少 10 个字符，最多 72 个 UTF-8 字节");
        return value;
    }

    static String nickname(String value) {
        String name=value.strip();
        check(!name.isBlank() && name.codePointCount(0,name.length())<=24 && !name.matches("(?s).*[<>\\p{C}].*"),"请使用 1–24 字的有效昵称");
        return name;
    }

    Identity find(long id) {
        return users.byId(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND,"用户不存在"));
    }

    record Session(Identity user,String token) {}

    private Session issue(long id,String previous) {
        String fresh=token();
        users.expire(digest(previous));
        users.addSession(id,digest(fresh));
        return new Session(find(id),fresh);
    }

    @Transactional
    public Session register(String address,String nickname,String password,String cookie) {
        long id=users.create(email(address),nickname(nickname),encoder.encode(password(password)),token(),cookie);
        return issue(id,cookie);
    }

    private long verify(String address,String password) {
        var credentials=users.credentials(email(address));
        boolean valid=password.getBytes(UTF_8).length<=72 && UTF_8.newEncoder().canEncode(password)
                && encoder.matches(password,credentials.map(UserRepository.Credentials::hash).orElse(dummy));
        if(!valid || credentials.isEmpty()) throw new ResponseStatusException(UNAUTHORIZED,"邮箱或密码有误");
        if(credentials.get().banned()) throw new ResponseStatusException(FORBIDDEN,"此账号已被封禁");
        return credentials.get().id();
    }

    @Transactional
    public Session login(String address,String password,String cookie) {
        return issue(verify(address,password),cookie);
    }

    @Transactional
    public Session change(Identity user,String current,String next,String cookie) {
        verify(user.email(),current);
        check(!current.equals(next),"新密码不能与原密码相同");
        users.changePassword(user.id(),encoder.encode(password(next)));
        return issue(user.id(),cookie);
    }

    @Transactional
    public Identity edit(Identity user,String name,String bio,String avatar) {
        check(Set.of("🌙","⭐","🌊","🌸","🍃","☀️").contains(avatar),"请选择可用头像");
        check(bio.codePointCount(0,bio.length())<=240 && !bio.replace("\n","").matches("(?s).*[<>\\p{C}].*"),"个人简介最多 240 字，不能包含标记");
        users.profile(user.id(),nickname(name),bio.strip(),avatar);
        return find(user.id());
    }

    void logout(String cookie) { users.expire(digest(cookie)); }
}
