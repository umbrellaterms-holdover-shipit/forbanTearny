package chatterbox;

import java.util.Objects;
import java.util.concurrent.ThreadFactory;
import java.util.function.Supplier;

/** Explicit composition of runtime capabilities. Each open owns a fresh provider transport. */
record OxygenHost(Supplier<ProviderTransport> providerFactory,SpeechHost speech,
                  ThreadFactory workers,Supplier<WikipediaHost> wikipediaFactory) {
    OxygenHost{
        Objects.requireNonNull(providerFactory);Objects.requireNonNull(speech);
        Objects.requireNonNull(workers);Objects.requireNonNull(wikipediaFactory);
    }
    ProviderTransport provider(){return Objects.requireNonNull(providerFactory.get());}
    WikipediaHost wikipedia(){return Objects.requireNonNull(wikipediaFactory.get());}
    static OxygenHost offline(){
        return new OxygenHost(ProviderTransport::disabled,SpeechHost.cachedOnly(),
                PortableHost.platformWorkers("oxygen-activity-"),WikipediaHost::offline);
    }
}
