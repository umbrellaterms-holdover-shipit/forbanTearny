package shared;

import java.util.*;

final class ErrorDetails {
    private static final Set<String> PY_TYPES=Set.of("ValueError","TypeError","KeyError","IndexError","AttributeError","NameError","ImportError","ModuleNotFoundError","FileNotFoundError","FileExistsError","PermissionError","OSError","IOError","RuntimeError","TimeoutError","ConnectionError","EOFError","UnicodeDecodeError","UnicodeEncodeError","JSONDecodeError","OverflowError","ZeroDivisionError","AssertionError","MemoryError","NotImplementedError","PortAudioError","OperationalError","IntegrityError","DatabaseError","ProgrammingError","KeyboardInterrupt","CancelledError","BudgetBlocked","OpenRouterError","SyntaxError","CalledProcessError");
    private static final Set<String> JAVA_TYPES=Set.of("IOException","EOFException","FileNotFoundException","NoSuchFileException","FileAlreadyExistsException","AccessDeniedException","IllegalArgumentException","IllegalStateException","NumberFormatException","NullPointerException","IndexOutOfBoundsException","ArrayIndexOutOfBoundsException","ClassCastException","UnsupportedOperationException","ArithmeticException","SecurityException","TimeoutException","InterruptedException","CancellationException","ExecutionException","RejectedExecutionException","OutOfMemoryError","StackOverflowError","AssertionError","ExceptionInInitializerError","NoClassDefFoundError","ClassNotFoundException","LineUnavailableException","UnsupportedAudioFileException","RemoteError","RuntimeException","Exception","HttpTimeoutException","ConnectException","OverlappingFileLockException");
    private static final Set<String> MODULES=Set.of("forbantearny.playground.worker","forbantearny.playground.registry","forbantearny.playground.shell","forbantearny.playground.audio_adapter","forbantearny.playground.signal_adapter","forbantearny.playground.tone_adapter","forbantearny.playground.mic_adapter","forbantearny.playground.corpus_adapter","forbantearny.playground.keflex_adapter","forbantearny.playground.genetics_adapter","forbantearny.playground.randomness_adapter","forbantearny.audio.pcm","forbantearny.audio.effects","forbantearny.audio.devices","forbantearny.audio.tones","forbantearny.audio.analysis","forbantearny.audio.composition","forbantearny.text_repository","forbantearny.config","forbantearny.resources","forbantearny.ipc.channel","forbantearny.language.search","forbantearny.language.corpus","forbantearny.language.nlp","forbantearny.language.words","forbantearny.speech.local","waves.chaos.keflex","waves.chaos.gametes","forbantearny.ant_colony","forbantearny.ant_tools","forbantearny.worker_ants","forbantearny.playground.ant_adapter","forbantearny.llm.openrouter");
    private ErrorDetails(){}
    static Map<String,Object> python(Object raw){
        Map<?,?> m=raw instanceof Map<?,?> map?map:Map.of();
        String type=m.get("type") instanceof String t&&PY_TYPES.contains(t)?t:"other-error";
        List<Object> frames=new ArrayList<>();
        if(m.get("frames") instanceof List<?> list){
            for(Object row:list){
                if(frames.size()==8)break;
                if(row instanceof Map<?,?> f&&f.get("source") instanceof String source&&MODULES.contains(source)
                        &&f.get("line") instanceof Number n&&n.longValue()>=1&&n.longValue()<=1000000)
                    frames.add(Map.of("source",source,"line",n.intValue()));
            }
        }
        return Map.of("language","python","type",type,"frames",frames);
    }
    static Map<String,Object> java(Throwable error){
        if(error==null)return Map.of("language","java","type","reported-failure","frames",List.of());
        Throwable cause=error;
        for(int i=0;i<5&&cause.getCause()!=null&&cause.getCause()!=cause;i++){
            if(cause instanceof PythonWorker.RemoteError remote)return remote.diagnostic;
            cause=cause.getCause();
        }
        if(cause instanceof PythonWorker.RemoteError remote)return remote.diagnostic;
        String kind=cause.getClass().getSimpleName();
        List<Object> frames=new ArrayList<>();
        for(StackTraceElement e:cause.getStackTrace()){
            if(frames.size()==8)break;
            String source=e.getClassName();
            if(source.matches("(?:shared|toys|capabilities|ganglion|overtone|maritime)\\.[A-Za-z_$][A-Za-z0-9_$]{0,100}")
                    &&e.getLineNumber()>0)
                frames.add(Map.of("source",source,"line",e.getLineNumber()));
        }
        return Map.of("language","java","type",JAVA_TYPES.contains(kind)?kind:"other-error","frames",frames);
    }
}
