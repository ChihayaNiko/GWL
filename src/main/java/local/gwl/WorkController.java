package local.gwl;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.Map;
import java.util.Collections;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.server.ResponseStatusException;

@RestController
class WorkController {
    private final WorkService service;
    private final Semaphore reads;
    private final MeterRegistry meters;
    private final StoryCache cache;
    WorkController(WorkService service,StoryCache cache,@Value("${gwl.traffic.concurrency:4}") int slots,MeterRegistry meters) {
        this.meters=meters;
        if(slots<1) throw new IllegalArgumentException("gwl.traffic.concurrency must be positive");
        this.service=service;
        this.cache=cache;
        this.reads=new Semaphore(slots,true);
        meters.gauge("gwl.read.waiting",reads,Semaphore::getQueueLength);
    }

    private String key(HttpServletRequest req,boolean download) {
        var headers=Collections.list(req.getHeaders("Idempotency-Key"));
        var ids=download?req.getParameterValues("requestId"):null;
        Story.check(headers.size()<=1 && (ids==null || ids.length==1 && headers.isEmpty()),"请仅提供一个请求标识");
        return ids!=null?ids[0]:headers.stream().findFirst().orElse(null);
    }

    @GetMapping("/list")
    Map<String,?> list(@AuthenticationPrincipal Identity user) { return Map.of("items",service.list(user)); }

    @GetMapping("/{action:download|preview}/{id}")
    ResponseEntity<byte[]> read(@PathVariable String action,@PathVariable long id,@RequestParam(required=false) Integer version,HttpServletRequest req) {
        boolean download=action.equals("download");
        String requestId=download?key(req,true):null;
        // Queue fairly before borrowing a connection, leaving capacity for unrelated transactions.
        try {
            if(!reads.tryAcquire(3,TimeUnit.SECONDS))
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"下载繁忙，请稍后重试");
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"请求已中断");
        }
        byte[] data;
        try {
            // Reject cached misses before opening the transaction or inserting a receipt.
            cache.checkReference(id,version);
            data=service.read(id,download,version,requestId);
        }
        finally { reads.release(); }
        meters.counter("gwl.read.success","action",action).increment();
        if(!download) return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(data);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition","attachment; filename=\"story-"+id+".gwl\"").body(data);
    }

    @PostMapping("/publish")
    Map<String,?> publish(@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        var o=Api.body(req,"file","rights","game","tags","note");
        return Map.of("id",service.publish(user,o,key(req,false)));
    }

    @GetMapping("/api/games")
    Map<String,?> games() { return Map.of("items",service.games()); }

    @GetMapping("/api/works/{id}/versions")
    Map<String,?> versions(@PathVariable long id) { return Map.of("items",service.versions(id)); }

    @PostMapping("/api/works/{id}/versions")
    Map<String,?> version(@PathVariable long id,@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        return Map.of("version",service.append(user,id,Api.body(req,"file","rights","note"),key(req,false)));
    }

    @PostMapping("/api/works/{id}/edit")
    Map<String,?> edit(@PathVariable long id,@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        service.edit(user,id,Api.body(req,"game","tags"));
        return Map.of();
    }

    @PostMapping("/{action:withdraw|star|report}")
    Map<String,?> update(@PathVariable String action,@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        var o=action.equals("report")?Api.body(req,"id","reason","detail"):Api.body(req,"id");
        service.update(user,action,o);
        return Map.of();
    }

    @GetMapping("/api/reports")
    Map<String,?> reports() { return Map.of("items",service.reports()); }

    @PostMapping("/api/reports/{id}")
    Map<String,?> resolve(@PathVariable long id,HttpServletRequest req) throws IOException {
        service.moderate(id,Api.body(req,"action").get("action").asText());
        return Map.of();
    }
}
