package local.gwl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import local.gwl.DiscoveryRepository.Work;
import static local.gwl.Story.check;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@Transactional(readOnly=true)
class Discovery {
    private final DiscoveryRepository repo;
    Discovery(DiscoveryRepository repo) { this.repo=repo; }
    static LocalDate date(Instant now) { return now.atOffset(ZoneOffset.ofHours(8)).toLocalDate(); }

    record Counts(long previews,long downloads,long hearts,long stars,long comments) {
        static final Counts ZERO=new Counts(0,0,0,0,0);
        long score(String metric) {
            return switch(metric) {
                case "hot" -> downloads+2*hearts+3*stars+2*comments;
                case "downloads" -> downloads;
                case "hearts" -> hearts;
                case "stars" -> stars;
                case "comments" -> comments;
                default -> throw new IllegalArgumentException("不支持的排行指标");
            };
        }
        Counts add(Counts other) {
            return new Counts(previews+other.previews,downloads+other.downloads,hearts+other.hearts,
                    stars+other.stars,comments+other.comments);
        }
        Map<String,Object> row(Object... pairs) {
            Map<String,Object> result=new LinkedHashMap<>();
            result.put("previews",previews);
            result.put("downloads",downloads);
            result.put("hearts",hearts);
            result.put("stars",stars);
            result.put("comments",comments);
            for(int i=0;i<pairs.length;i+=2) result.put((String)pairs[i],pairs[i+1]);
            return result;
        }
    }

    private static Work require(List<Work> works,long id) {
        check(id>0,"作品编号无效");
        return works.stream().filter(w->w.id()==id).findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"作品不可用"));
    }

    public Map<String,?> studio(Identity author,int days,Long id) {
        check(Set.of(7,30,90).contains(days),"请选择 7、30 或 90 天");
        var works=repo.works(author,true,null);
        var scope=id==null?works:List.of(require(works,id));
        Counts totals=scope.stream().map(Work::counts).reduce(Counts.ZERO,Counts::add);
        LocalDate end=date(Instant.now()),start=end.minusDays(days-1);
        var values=new HashMap<LocalDate,Counts>();
        for(var b:repo.activity(start,end,author.principal(),id,null)) values.put(b.day(),b.counts());
        var daily=start.datesUntil(end.plusDays(1))
                .map(d->values.getOrDefault(d,Counts.ZERO).row("date",d.toString())).toList();
        var items=works.stream().map(w->w.counts().row("id",w.id(),"title",w.title(),
                "game",w.game(),"version",w.version())).toList();
        return Map.of("items",items,"daily",daily,"totals",totals.row("works",scope.size(),
                "followers",repo.followers(author.id())));
    }

    record Rank(long id,long score,long downloads,long hearts,long stars,long comments) {}

    public List<Rank> rankings(int days,String metric,Long game) {
        check(Set.of(0,1,7,30).contains(days),"榜单周期无效");
        check(game==null || game>0,"游戏编号无效");
        Counts.ZERO.score(metric);
        var scores=new HashMap<Long,Counts>();
        if(days==0) {
            for(var w:repo.works(null,false,game)) scores.put(w.id(),w.counts());
        } else {
            var end=date(Instant.now());
            for(var b:repo.activity(end.minusDays(days-1),end,null,null,game)) scores.put(b.id(),b.counts());
        }
        var ranks=new ArrayList<Rank>();
        scores.forEach((id,c)->{
            long score=c.score(metric);
            if(score>0) ranks.add(new Rank(id,score,c.downloads,c.hearts,c.stars,c.comments));
        });
        return ranks.stream().sorted(Comparator.comparingLong(Rank::score).thenComparingLong(Rank::id)
                .reversed()).limit(50).toList();
    }

    record Pick(long id,String reason,int relevance,long popularity) {}

    public List<Map<String,Object>> recommendations(Identity viewer,Long id) {
        var works=repo.works(viewer,false,null);
        Work source=id==null?null:require(works,id);
        var games=new HashSet<Long>();
        var tags=new HashSet<String>();
        for(var w:works) {
            if(source==null?w.reacted():w.id()==source.id()) {
                games.add(w.gameId());
                tags.addAll(w.tags());
            }
        }
        var picks=new ArrayList<Pick>();
        for(var w:works) {
            if(source!=null && w.id()==source.id()) continue;
            if(source==null && (w.reacted() || viewer!=null && viewer.id()==w.authorId())) continue;
            boolean sameAuthor=source!=null && source.authorId()>0 && source.authorId()==w.authorId();
            boolean follows=source==null && w.follows();
            boolean game=games.contains(w.gameId()) && !"未分类".equals(w.game());
            var common=w.tags().stream().filter(tags::contains).toList();
            int relevance=(follows?8:0)+(game?6:0)+(sameAuthor?4:0)+common.size()*2;
            if(source!=null && relevance==0) continue;
            long popular=w.counts().score("hot");
            String reason=follows?"来自你关注的作者":game?(source==null?"你喜欢的游戏 · ":"同一游戏 · ")+w.game()
                    :sameAuthor?"同一作者的作品":!common.isEmpty()?"相同标签 · "+common.get(0)
                    :popular>0?"社区热门":"最新发布";
            picks.add(new Pick(w.id(),reason,relevance,popular));
        }
        return picks.stream().sorted(Comparator.comparingInt(Pick::relevance).thenComparingLong(Pick::popularity)
                .thenComparingLong(Pick::id).reversed()).limit(6)
                .map(p->Map.<String,Object>of("id",p.id(),"reason",p.reason())).toList();
    }
}
