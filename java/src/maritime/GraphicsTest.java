package maritime;

import org.joml.Matrix4f;
import org.lwjgl.Version;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33.*;
import static org.lwjgl.system.MemoryUtil.NULL;

/** Independent dependency and GPU smoke test; not the game renderer yet. */
public final class GraphicsTest {
    static final String VERTEX = """
        #version 330 core
        layout(location=0) in vec2 position;
        layout(location=1) in vec3 color;
        uniform mat4 transform;
        out vec3 tint;
        void main() { gl_Position=transform*vec4(position,0.0,1.0); tint=color; }
        """;
    static final String FRAGMENT = """
        #version 330 core
        in vec3 tint;
        out vec4 pixel;
        void main() { pixel=vec4(tint,1.0); }
        """;
    static int shader(int type, String code) {
        int id=glCreateShader(type);
        glShaderSource(id,code); glCompileShader(id);
        if(glGetShaderi(id,GL_COMPILE_STATUS)==GL_FALSE) {
            String error=glGetShaderInfoLog(id); glDeleteShader(id);
            throw new IllegalStateException(error);
        }
        return id;
    }
    public static void main(String[] args) {
        GLFWErrorCallback callback=GLFWErrorCallback.createPrint(System.err);
        callback.set();
        long window=NULL;
        int vao=0,vbo=0,program=0,vs=0,fs=0;
        boolean context=false;
        try {
            if(!glfwInit()) throw new IllegalStateException("GLFW initialization failed");
            glfwDefaultWindowHints();
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,3);
            glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);
            window=glfwCreateWindow(800,600,"Maritime Age | GPU check (Esc to exit)",NULL,NULL);
            if(window==NULL) throw new IllegalStateException("OpenGL 3.3 window could not be created");
            glfwMakeContextCurrent(window); GL.createCapabilities(); context=true;
            glfwSwapInterval(1);
            System.out.println("Java: "+System.getProperty("java.version"));
            System.out.println("LWJGL: "+Version.getVersion());
            System.out.println("GPU: "+glGetString(GL_RENDERER));
            System.out.println("OpenGL: "+glGetString(GL_VERSION));
            vs=shader(GL_VERTEX_SHADER,VERTEX); fs=shader(GL_FRAGMENT_SHADER,FRAGMENT);
            program=glCreateProgram(); glAttachShader(program,vs); glAttachShader(program,fs);
            glLinkProgram(program);
            if(glGetProgrami(program,GL_LINK_STATUS)==GL_FALSE) throw new IllegalStateException(glGetProgramInfoLog(program));
            int transform=glGetUniformLocation(program,"transform");
            vao=glGenVertexArrays(); glBindVertexArray(vao);
            vbo=glGenBuffers(); glBindBuffer(GL_ARRAY_BUFFER,vbo);
            glBufferData(GL_ARRAY_BUFFER,new float[]{0,.60f,.3f,.85f,.7f, -.55f,-.4f,.2f,.5f,.95f, .55f,-.4f,.95f,.65f,.25f},GL_STATIC_DRAW);
            glVertexAttribPointer(0,2,GL_FLOAT,false,5*Float.BYTES,0L); glEnableVertexAttribArray(0);
            glVertexAttribPointer(1,3,GL_FLOAT,false,5*Float.BYTES,2L*Float.BYTES); glEnableVertexAttribArray(1);
            Matrix4f matrix=new Matrix4f(); float[] values=new float[16]; int[] w={0},h={0};
            System.out.println("GPU shader and JOML setup succeeded. Expect a rotating colored triangle.");
            while(!glfwWindowShouldClose(window)) {
                glfwPollEvents();
                if(glfwGetKey(window,GLFW_KEY_ESCAPE)==GLFW_PRESS) glfwSetWindowShouldClose(window,true);
                glfwGetFramebufferSize(window,w,h);
                if(w[0]==0||h[0]==0){glfwWaitEventsTimeout(.1);continue;}
                glViewport(0,0,w[0],h[0]); glClearColor(.055f,.10f,.15f,1); glClear(GL_COLOR_BUFFER_BIT);
                float aspect=(float)w[0]/h[0];
                matrix.identity().scale(Math.min(1f,1f/aspect),Math.min(1f,aspect),1f).rotateZ((float)glfwGetTime()*.6f);
                glUseProgram(program); glUniformMatrix4fv(transform,false,matrix.get(values));
                glBindVertexArray(vao); glDrawArrays(GL_TRIANGLES,0,3);
                glfwSwapBuffers(window);
            }
        } finally {
            if(context){if(vbo!=0)glDeleteBuffers(vbo);if(vao!=0)glDeleteVertexArrays(vao);if(program!=0)glDeleteProgram(program);if(vs!=0)glDeleteShader(vs);if(fs!=0)glDeleteShader(fs);GL.setCapabilities(null);}
            if(window!=NULL)glfwDestroyWindow(window);
            glfwTerminate(); glfwSetErrorCallback(null); callback.free();
        }
    }
}
