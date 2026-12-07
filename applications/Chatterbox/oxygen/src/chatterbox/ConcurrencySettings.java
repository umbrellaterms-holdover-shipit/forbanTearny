package chatterbox;

import java.io.IOException;
import java.util.Map;
import static chatterbox.Json.*;

/** Process-start resource envelope. Activity workers and paid requests are separate limits. */
record ConcurrencySettings(int workers,int capacity,int inference){
    static final int DEFAULT_WORKERS=4,DEFAULT_CAPACITY=128,DEFAULT_INFERENCE=4;
    ConcurrencySettings{
        if(workers<1||workers>100)throw new IllegalArgumentException("Concurrent activity workers must be 1–100");
        if(capacity<workers||capacity>1000)throw new IllegalArgumentException("Activity capacity must be at least the worker count and at most 1000");
        if(inference<1||inference>100)throw new IllegalArgumentException("Concurrent model requests must be 1–100");
    }
    static ConcurrencySettings from(Map<String,Object> cfg){
        return new ConcurrencySettings(integer(cfg,"activity_workers",DEFAULT_WORKERS),
            integer(cfg,"activity_capacity",DEFAULT_CAPACITY),integer(cfg,"inference_concurrency",DEFAULT_INFERENCE));
    }
    private static int integer(Map<String,Object> cfg,String key,int fallback){
        if(!cfg.containsKey(key))return fallback;
        Object raw=cfg.get(key);
        if(!(raw instanceof Number num)||!Double.isFinite(num.doubleValue())||num.doubleValue()!=num.intValue())
            throw new IllegalArgumentException(key+" must be a whole number");
        return num.intValue();
    }
    void apply(Map<String,Object> cfg){cfg.put("activity_workers",workers);cfg.put("activity_capacity",capacity);cfg.put("inference_concurrency",inference);}
}
