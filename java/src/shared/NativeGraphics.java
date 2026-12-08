package shared;

/** GLFW is process-global. Hold ownership from startup through native cleanup. */
public final class NativeGraphics {
    private static String owner;
    private NativeGraphics(){}
    public static synchronized boolean acquire(String id){
        if(id==null||id.isBlank()||owner!=null)return false;
        owner=id;return true;
    }
    public static synchronized void release(String id){
        if(owner!=null&&owner.equals(id))owner=null;
    }
}
