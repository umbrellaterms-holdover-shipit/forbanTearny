package shared;

import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.LongConsumer;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33.*;
import static org.lwjgl.system.MemoryUtil.NULL;

/** Reusable GLFW scene lifecycle. Caller owns the main/render thread for the entire run.
 * A scene is a real separate window, never an embedded Swing component.
 */
public final class NativeScene {
    private NativeScene(){}
    private static final String VERTEX="""
        #version 330 core
        layout(location=0) in vec3 position;
        layout(location=1) in vec3 color;
        uniform mat4 transform;
        out vec3 tint;
        void main(){ gl_Position=transform*vec4(position,1.0); tint=color; }
        """;
    private static final String FRAGMENT="""
        #version 330 core
        in vec3 tint;
        out vec4 pixel;
        void main(){ pixel=vec4(tint,1.0); }
        """;
    /** Reports completed simulation update, CPU-side draw submission, and swap duration separately.
     * GPU completion is NOT measured by the draw callback.
     */
    public record Observers(LongConsumer update,LongConsumer draw,LongConsumer swap,LongConsumer frame){}
    public static void run(String title,BooleanSupplier running,DoubleSupplier radiansPerSecond,Observers observers){
        String owner="builder-native-scene";
        if(!NativeGraphics.acquire(owner))throw new IllegalStateException("GLFW already owned by another scene");
        GLFWErrorCallback callback=null;boolean initialized=false,context=false;
        long window=NULL;int vao=0,vbo=0,program=0,vs=0,fs=0;
        try{
            callback=GLFWErrorCallback.createPrint(System.err);callback.set();
            if(!glfwInit())throw new IllegalStateException("GLFW initialization failed");
            initialized=true;glfwDefaultWindowHints();
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,3);
            glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);
            window=glfwCreateWindow(800,600,title,NULL,NULL);
            if(window==NULL)throw new IllegalStateException("OpenGL 3.3 window creation failed");
            glfwMakeContextCurrent(window);GL.createCapabilities();context=true;glfwSwapInterval(1);
            System.out.println("Builder GPU: "+glGetString(GL_RENDERER)+" / "+glGetString(GL_VERSION));
            vs=shader(GL_VERTEX_SHADER,VERTEX);fs=shader(GL_FRAGMENT_SHADER,FRAGMENT);
            program=glCreateProgram();glAttachShader(program,vs);glAttachShader(program,fs);glLinkProgram(program);
            if(glGetProgrami(program,GL_LINK_STATUS)==GL_FALSE)throw new IllegalStateException(glGetProgramInfoLog(program));
            int transform=glGetUniformLocation(program,"transform");
            float[] mesh=SceneMesh.cube();
            vao=glGenVertexArrays();glBindVertexArray(vao);vbo=glGenBuffers();glBindBuffer(GL_ARRAY_BUFFER,vbo);
            glBufferData(GL_ARRAY_BUFFER,mesh,GL_STATIC_DRAW);
            glVertexAttribPointer(0,3,GL_FLOAT,false,6*Float.BYTES,0L);glEnableVertexAttribArray(0);
            glVertexAttribPointer(1,3,GL_FLOAT,false,6*Float.BYTES,3L*Float.BYTES);glEnableVertexAttribArray(1);
            glEnable(GL_DEPTH_TEST);
            Matrix4f matrix=new Matrix4f();float[] values=new float[16];int[] width={0},height={0};
            long frame=0;double angle=0,last=glfwGetTime();
            while(running.getAsBoolean()&&!glfwWindowShouldClose(window)){
                glfwPollEvents();
                if(glfwGetKey(window,GLFW_KEY_ESCAPE)==GLFW_PRESS)break;
                glfwGetFramebufferSize(window,width,height);
                if(width[0]<=0||height[0]<=0){glfwWaitEventsTimeout(.05);last=glfwGetTime();continue;}
                long began=System.nanoTime();double now=glfwGetTime();
                double speed=radiansPerSecond.getAsDouble();
                if(!Double.isFinite(speed))speed=0;
                angle=(angle+Math.max(0,Math.min(.1,now-last))*Math.max(-12,Math.min(12,speed)))%(2*Math.PI);last=now;
                matrix.identity().perspective((float)Math.toRadians(45),(float)width[0]/height[0],.1f,100f)
                    .translate(0,0,-3.6f).rotateX(.42f).rotateY((float)angle);
                observers.update().accept(System.nanoTime()-began);
                began=System.nanoTime();
                glViewport(0,0,width[0],height[0]);glClearColor(.055f,.09f,.13f,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                glUseProgram(program);glUniformMatrix4fv(transform,false,matrix.get(values));glBindVertexArray(vao);
                glDrawArrays(GL_TRIANGLES,0,mesh.length/6);
                observers.draw().accept(System.nanoTime()-began);
                began=System.nanoTime();glfwSwapBuffers(window);observers.swap().accept(System.nanoTime()-began);
                observers.frame().accept(++frame);
            }
        }finally{
            try{
                try{
                    if(context){if(vbo!=0)glDeleteBuffers(vbo);if(vao!=0)glDeleteVertexArrays(vao);if(program!=0)glDeleteProgram(program);if(vs!=0)glDeleteShader(vs);if(fs!=0)glDeleteShader(fs);GL.setCapabilities(null);}
                }finally{
                    try{if(window!=NULL)glfwDestroyWindow(window);}finally{if(initialized)glfwTerminate();}
                }
            }finally{
                try{if(callback!=null){glfwSetErrorCallback(null);callback.free();}}finally{NativeGraphics.release(owner);}
            }
        }
    }
    private static int shader(int type,String source){
        int id=glCreateShader(type);glShaderSource(id,source);glCompileShader(id);
        if(glGetShaderi(id,GL_COMPILE_STATUS)==GL_FALSE){String reason=glGetShaderInfoLog(id);glDeleteShader(id);throw new IllegalStateException(reason);}
        return id;
    }
}
