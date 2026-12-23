package local.gwl;

import java.util.Map;

record Identity(long id, String principal, String email, String nickname, String bio, String avatar, String role) {
    Map<String,Object> publicView() {
        return Map.of("id",id,"nickname",nickname,"bio",bio,"avatar",avatar,"role",role);
    }

    Map<String,Object> privateView() {
        var result = new java.util.HashMap<>(publicView());
        result.put("email",email);
        return result;
    }
}
