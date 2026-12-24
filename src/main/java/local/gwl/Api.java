package local.gwl;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.Map;
import static java.nio.charset.StandardCharsets.UTF_8;

@RestControllerAdvice
class Api {
    static JsonNode body(HttpServletRequest req,String... keys) throws IOException {
        boolean publish=req.getRequestURI().equals("/publish");
        int limit=(publish || req.getRequestURI().endsWith("/versions"))?3*Story.LIMIT:16384;
        byte[] bytes=req.getInputStream().readNBytes(limit+1);
        Story.check(bytes.length<=limit,"请求过大");
        try {
            var node=Story.decode(UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
            if(publish && node.size()==2) keys=new String[]{"file","rights"};
            if(req.getRequestURI().endsWith("/subscription") && "read".equals(node.path("action").asText()))
                keys=new String[]{"action","version"};
            Story.fields(node,keys);
            for(String key:keys)
                if(!key.equals("id") && !key.equals("parentId") && !key.equals("version") && !key.equals("line")) Story.check(node.get(key).isTextual(),"请使用文本字段");
            return node;
        } catch(CharacterCodingException e) { throw new IllegalArgumentException("请使用 UTF-8"); }
    }

    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String,String> invalidNumber() { return Map.of("error","无效的编号或版本号"); }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String,String> invalid(IllegalArgumentException e) { return Map.of("error",e.getMessage()); }

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    Map<String,String> duplicate() { return Map.of("error","邮箱或昵称已被使用"); }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> rejected(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("error",e.getReason()==null?"作品不可用":e.getReason()));
    }
}
