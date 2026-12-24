package local.gwl;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static local.gwl.Story.*;
import static org.springframework.http.HttpStatus.*;

@Service
class WorkService implements ApplicationRunner {
    private final WorkRepository works;
    private final Catalog catalog;
    private final SocialService social;
    private final AdminService admin;
    private final Transfers transfers;
    private final StoryCache cache;
    WorkService(StoryCache cache,Transfers transfers,WorkRepository works,Catalog catalog,SocialService social,AdminService admin) {
        this.cache=cache;
        this.transfers=transfers;
        this.works=works;
        this.catalog=catalog;
        this.social=social;
        this.admin=admin;
    }

    @Override @Transactional
    public void run(ApplicationArguments args) throws IOException {
        if(works.empty()) seed();
        catalog.importMissing();
    }

    private void seed() throws IOException {
        for(JsonNode row:decode(new ClassPathResource("demo.json").getContentAsString(UTF_8))) {
            String story=row.get(1).toString();
            parse(story);
            works.insert("demo",row.get(0).asText(),"original",story);
        }
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> list(Identity user) {
        var items=works.list(user==null?"":user.principal());
        social.enrich(items,user);
        return items;
    }

    @Transactional
    public byte[] read(long id,boolean download,Integer version,String key) {
        if(version!=null) check(version>0,"版本号必须大于零");
        var receipt=transfers.claim("download",key,id+":"+version);
        if(receipt.replay()) version=receipt.result().intValue();
        var snapshot=cache.loadVisible(id,version);
        byte[] raw=snapshot.bytes();
        if(!receipt.replay()) {
            works.recordTraffic(id,download);
            transfers.finish(receipt,snapshot.version());
        }
        return raw;
    }

    @Transactional
    public long publish(Identity user,JsonNode o,String key) {
        var receipt=transfers.upload(user,"publish",key,o);
        if(receipt.replay()) return receipt.result();
        String file=o.get("file").asText(),rights=o.get("rights").asText();
        check(Set.of("original","licensed").contains(rights),"请确认版权");
        String title=parse(file).get("title").asText();
        long id=works.insert(user.principal(),user.nickname(),rights,file);
        catalog.create(id,o.path("game").asText("未分类"),o.path("tags").asText(""),title,file,rights,
                Catalog.note(o.path("note").asText(""),false));
        cache.published(id,1);
        social.published(user,id,title,false);
        transfers.finish(receipt,id);
        return id;
    }

    private void own(Identity user,long id) {
        var owner=works.lockOwner(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(!owner.equals(user.principal())) throw new ResponseStatusException(FORBIDDEN,"仅作者可以修改作品");
    }

    @Transactional
    public void edit(Identity user,long id,JsonNode o) {
        own(user,id);
        catalog.classify(id,o.get("game").asText(),o.get("tags").asText());
    }

    @Transactional
    public int append(Identity user,long id,JsonNode o,String key) {
        var receipt=transfers.upload(user,"version:"+id,key,o);
        String file=o.get("file").asText(),rights=o.get("rights").asText();
        check(Set.of("original","licensed").contains(rights),"请确认版权");
        String title=parse(file).get("title").asText();
        own(user,id);
        if(receipt.replay()) return receipt.result().intValue();
        int version=catalog.append(id,title,file,rights,Catalog.note(o.get("note").asText(),true));
        cache.published(id,version);
        social.published(user,id,title,true);
        transfers.finish(receipt,version);
        return version;
    }

    List<Map<String,Object>> games() { return catalog.games(); }

    List<Map<String,Object>> versions(long id) {
        var list=catalog.versions(id);
        if(list.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        return list;
    }

    @Transactional
    public void update(Identity user,String action,JsonNode o) {
        JsonNode value=o.get("id");
        long id=value.longValue();
        check(value.isIntegralNumber() && value.canConvertToLong() && id>0 && id<1000000000000L,"作品编号无效");
        String owner=works.lockOwner(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        switch(action) {
            case "withdraw" -> {
                if(!owner.equals(user.principal())) throw new ResponseStatusException(FORBIDDEN,"仅作者可以撤回");
                works.hide(id);
            }
            case "star" -> works.toggle(user.principal(),id);
            case "report" -> {
                String reason=o.get("reason").asText();
                check(Set.of("版权侵权","违规内容","其他").contains(reason),"请选择举报原因");
                works.report(user.principal(),id,reason,clean(o.get("detail"),500));
            }
            default -> throw new IllegalArgumentException("未知操作");
        }
    }

    List<Map<String,Object>> reports() { return admin.reports(null); }

    public void moderate(long id,String action) {
        var auth=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if(auth==null || !(auth.getPrincipal() instanceof Identity actor))
            throw new ResponseStatusException(UNAUTHORIZED,"请先登录");
        admin.report(actor,id,action,action.equals("remove")?"旧版审核入口确认下架":"旧版审核入口驳回举报");
    }
}
