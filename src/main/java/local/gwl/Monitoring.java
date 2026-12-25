package local.gwl;

import io.micrometer.core.instrument.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;
import java.util.*;
import java.util.function.Supplier;
import java.security.MessageDigest;
import static java.nio.charset.StandardCharsets.UTF_8;

@Configuration
class Monitoring {
    static boolean allows(String key,String header) {
        return key.length()>=32 && header!=null &&
            MessageDigest.isEqual(("Bearer "+key).getBytes(UTF_8),header.getBytes(UTF_8));
    }

    @Bean org.springframework.beans.factory.SmartInitializingSingleton workshopMeters(MeterRegistry registry,
            StoryCache cache,ObjectProvider<DanmakuPipeline> pipeline,ObjectProvider<DanmakuSockets> sockets) {
        return ()->{
            bind(registry,"cache",cache::metrics);
            pipeline.ifAvailable(p->bind(registry,"pipeline",p::metrics));
            sockets.ifAvailable(s->bind(registry,"socket",s::metrics));
        };
    }

    private final List<Supplier<Map<String,?>>> sources=new ArrayList<>();
    private static final Set<String> LEVELS=Set.of("sessions","rooms","localEntries","redisEnabled","redisCircuitOpen");
    private void bind(MeterRegistry registry,String subsystem,Supplier<Map<String,?>> source) {
        sources.add(source);
        for(String key:source.get().keySet()) {
            String name="gwl."+subsystem+"."+key.replaceAll("([A-Z])",".$1").toLowerCase(Locale.ROOT);
            if(LEVELS.contains(key)) {
                Gauge.builder(name,()->{
                    Object value=source.get().get(key);
                    return value instanceof Boolean flag ? (flag?1:0) : ((Number)value).doubleValue();
                }).register(registry);
            } else FunctionCounter.builder(name,source,s->((Number)s.get().get(key)).doubleValue())
                    .register(registry);
        }
    }
}
