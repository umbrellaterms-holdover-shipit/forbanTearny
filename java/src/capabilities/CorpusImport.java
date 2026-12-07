package capabilities;

import shared.Json;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import javax.xml.stream.*;

final class CorpusImport {
    static final long MAX_FILE=256L*1024*1024, MAX_EXPORT=8L*1024*1024*1024;
    static final int CHUNK=6000;
    static final Pattern EXPORT=Pattern.compile("conversations(?:[-_]\\d+)?\\.json$",Pattern.CASE_INSENSITIVE);
    static final Set<String> EXT=Set.of("txt","md","markdown","rst","org","text","csv","tsv","json","jsonl","xml","html","htm","log","zip","docx","py","java","js","ts","c","cpp","h","sql","tex");
    static final Set<String> SKIP=Set.of("appdata","windows","program files","program files (x86)","node_modules","venv","env","__pycache__","build","dist","secrets","credentials","cache","system volume information","$recycle.bin","models","site-packages","out");
    private static final Pattern SECRET=Pattern.compile("(^|[._-])(passwords?|credentials?|secrets?|tokens?|api[_-]?keys?)([._-]|$)",Pattern.CASE_INSENSITIVE);
    interface Sink {void add(String locator,String body)throws IOException;}
    static String extension(Path p){String n=p.getFileName().toString().toLowerCase(Locale.ROOT);int at=n.lastIndexOf('.');return at<0?"":n.substring(at+1);}
    static boolean eligible(Path p){
        String n=p.getFileName().toString();return !n.startsWith(".")&&EXT.contains(extension(p))&&!SECRET.matcher(n).find()&&!Files.isSymbolicLink(p);
    }
    static long limit(Path p){return extension(p).equals("zip")||EXPORT.matcher(p.getFileName().toString()).matches()?MAX_EXPORT:MAX_FILE;}
    private static BufferedReader reader(InputStream input)throws IOException{
        PushbackInputStream p=new PushbackInputStream(input,3);
        byte[] b=p.readNBytes(3);Charset charset=StandardCharsets.UTF_8;int skip=0;
        if(b.length>=3&&(b[0]&255)==239&&(b[1]&255)==187&&(b[2]&255)==191)skip=3;
        else if(b.length>=2&&(b[0]&255)==255&&(b[1]&255)==254){charset=StandardCharsets.UTF_16LE;skip=2;}
        else if(b.length>=2&&(b[0]&255)==254&&(b[1]&255)==255){charset=StandardCharsets.UTF_16BE;skip=2;}
        p.unread(b,skip,b.length-skip);
        return new BufferedReader(new InputStreamReader(p,charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)));
    }
    private static void pieces(String text,String locator,Sink sink)throws IOException{
        int part=0;
        for(int at=0;at<text.length();){
            int end=Math.min(at+CHUNK,text.length());
            if(end<text.length()&&Character.isHighSurrogate(text.charAt(end-1)))end--;
            if(end<text.length()){
                int space=Math.max(text.lastIndexOf(' ',end-1),text.lastIndexOf('\n',end-1));
                if(space>at+CHUNK/2)end=space+1;
            }
            String body=text.substring(at,end);at=end;
            if(!body.isBlank())sink.add(locator+" / part "+(++part),body);
        }
    }
    static void parse(Path path,Sink sink)throws Exception{
        String ext=extension(path);
        if(ext.equals("zip")||ext.equals("docx")){
            try(ZipFile zip=new ZipFile(path.toFile())){
                if(ext.equals("docx")){
                    ZipEntry e=zip.getEntry("word/document.xml");if(e==null||e.getSize()<0||e.getSize()>32L*1024*1024)throw new IOException("Missing or oversized DOCX XML");
                    try(InputStream in=zip.getInputStream(e)){
                        XMLInputFactory factory=XMLInputFactory.newFactory();
                        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
                        factory.setProperty("javax.xml.stream.isSupportingExternalEntities",false);
                        XMLStreamReader xml=factory.createXMLStreamReader(in);
                        StringBuilder p=new StringBuilder();boolean inText=false;int number=0;
                        try{
                            while(xml.hasNext()){
                                int event=xml.next();
                                if(event==XMLStreamConstants.START_ELEMENT&&xml.getLocalName().equals("t"))inText=true;
                                else if(event==XMLStreamConstants.CHARACTERS&&inText)p.append(xml.getText());
                                else if(event==XMLStreamConstants.END_ELEMENT){
                                    if(xml.getLocalName().equals("t"))inText=false;
                                    if(xml.getLocalName().equals("p")){pieces(p.toString(),"paragraph "+(++number),sink);p.setLength(0);}
                                }
                            }
                        }finally{xml.close();}
                    }return;
                }
                List<? extends ZipEntry> entries=Collections.list(zip.entries());
                List<? extends ZipEntry> canonical=entries.stream().filter(e->!e.isDirectory()&&(e.getName().equals("canonical_corpus/messages.jsonl")||e.getName().endsWith("/canonical_corpus/messages.jsonl"))).toList();
                if(!canonical.isEmpty()){
                    for(ZipEntry e:canonical){
                        if(e.getSize()<0||e.getSize()>MAX_FILE)throw new IOException("Canonical messages exceed 256 MiB");
                        try(BufferedReader in=reader(zip.getInputStream(e))){
                            int line=0;String raw;
                            while((raw=boundedLine(in,8*1024*1024))!=null){
                                line++;if(raw.isBlank())continue;
                                if(Json.read(raw) instanceof Map<?,?> m&&roles(m.get("role"))&&m.get("text") instanceof String t)
                                    pieces(t,e.getName()+":"+line+" ("+m.get("role")+")",sink);
                            }
                        }
                    }return;
                }
                var exports=entries.stream().filter(e->!e.isDirectory()&&EXPORT.matcher(e.getName().substring(e.getName().lastIndexOf('/')+1)).matches()).sorted(Comparator.comparing(ZipEntry::getName)).toList();
                if(exports.isEmpty())throw new IOException("ZIP has no recognized conversation export");
                for(ZipEntry e:exports){
                    if(e.getSize()<0||e.getSize()>MAX_EXPORT)throw new IOException("Conversation member exceeds 8 GiB");
                    try(BufferedReader in=reader(zip.getInputStream(e))){export(in,e.getName(),sink);}
                }
            }return;
        }
        try(BufferedReader in=reader(Files.newInputStream(path))){
            if(EXPORT.matcher(path.getFileName().toString()).matches()){export(in,path.getFileName().toString(),sink);return;}
            char[] buf=new char[CHUNK];StringBuilder pending=new StringBuilder();int n,part=0;
            while((n=in.read(buf))>=0){
                for(int i=0;i<n;i++)if(buf[i]==0)throw new IOException("Binary file");
                pending.append(buf,0,n);
                while(pending.length()>=CHUNK){
                    int end=CHUNK;if(Character.isHighSurrogate(pending.charAt(end-1)))end--;
                    int space=Math.max(pending.lastIndexOf(" ",end-1),pending.lastIndexOf("\n",end-1));
                    if(space>CHUNK/2)end=space+1;
                    String body=pending.substring(0,end);pending.delete(0,end);
                    if(!body.isBlank())sink.add("part "+(++part),body);
                }
            }
            if(!pending.toString().isBlank())sink.add("part "+(++part),pending.toString());
        }
    }
    private static String boundedLine(Reader in,int limit)throws IOException{
        StringBuilder s=new StringBuilder();int c;
        while((c=in.read())!=-1&&c!='\n'){if(s.length()>=limit)throw new IOException("Conversation record exceeds limit");s.append((char)c);}
        return c==-1&&s.length()==0?null:s.toString();
    }
    private static int nonspace(Reader in)throws IOException{int c;do{c=in.read();}while(c!=-1&&Character.isWhitespace(c));return c;}
    // One top-level object at a time; nested arrays/objects and escaped strings.
    static void export(Reader in,String member,Sink sink)throws IOException{
        if(nonspace(in)!='[')throw new IOException("Expected conversation JSON array");
        int c=nonspace(in);if(c==']'){if(nonspace(in)!=-1)throw new IOException("Trailing JSON");return;}
        while(true){
            if(c!='{')throw new IOException("Expected conversation object");
            StringBuilder raw=new StringBuilder("{");int depth=1;boolean quoted=false,escape=false;
            while(depth>0){
                c=in.read();if(c==-1)throw new IOException("Truncated conversation");
                if(raw.length()>=64*1024*1024)throw new IOException("Conversation exceeds 64 Mi characters");
                raw.append((char)c);
                if(quoted){if(escape)escape=false;else if(c=='\\')escape=true;else if(c=='"')quoted=false;}
                else if(c=='"')quoted=true;else if(c=='{'||c=='[')depth++;else if(c=='}'||c==']')depth--;
            }
            Object value=Json.read(raw.toString());if(!(value instanceof Map<?,?> m))throw new IOException("Invalid conversation");
            conversation(m,member,sink);
            c=nonspace(in);if(c==']')break;if(c!=',')throw new IOException("Expected comma");c=nonspace(in);
        }
        if(nonspace(in)!=-1)throw new IOException("Trailing JSON");
    }
    private static String str(Object o){return o instanceof String s?s:"";}
    private static String first(Object... options){for(Object o:options)if(o instanceof String s&&!s.isBlank())return s;return "";}
    private static boolean roles(Object role){return "user".equals(role)||"assistant".equals(role);}
    private static void conversation(Map<?,?> m,String member,Sink sink)throws IOException{
        String cid=first(m.get("conversation_id"),m.get("id"),m.get("uuid"),"conversation");
        String title=first(m.get("title"),m.get("name"),"Untitled");if(title.length()>300)title=title.substring(0,300);
        if(m.get("mapping") instanceof Map<?,?> mapping){
            for(var item:mapping.entrySet()){
                if(!(item.getValue() instanceof Map<?,?> node)||!(node.get("message") instanceof Map<?,?> msg))continue;
                if(!(msg.get("author") instanceof Map<?,?> author)||!roles(author.get("role")))continue;
                if(msg.get("metadata") instanceof Map<?,?> metadata&&Boolean.TRUE.equals(metadata.get("is_visually_hidden_from_conversation")))continue;
                if(msg.get("recipient")!=null&&!"all".equals(msg.get("recipient")))continue;
                String text="";
                if(msg.get("content") instanceof Map<?,?> content){
                    String type=first(content.get("content_type"),"text");if(!Set.of("text","multimodal_text").contains(type))continue;
                    if(content.get("parts") instanceof List<?> parts){
                        StringJoiner out=new StringJoiner("\n");for(Object part:parts){
                            if(part instanceof String s)out.add(s);
                            else if(part instanceof Map<?,?> block&&"text".equals(first(block.get("type"),"text"))&&block.get("text") instanceof String s)out.add(s);
                        }text=out.toString();
                    }else text=str(content.get("text"));
                }else text=str(msg.get("content"));
                pieces(text,member+" | "+title+" | conversation "+cid+" | message "+first(msg.get("id"),item.getKey())+" ("+author.get("role")+")",sink);
            }
        }else if(m.get("chat_messages") instanceof List<?> messages){
            int i=0;for(Object item:messages){
                i++;if(!(item instanceof Map<?,?> msg))continue;
                String role=str(msg.get("sender"));if(role.equals("human"))role="user";if(!roles(role))continue;
                String text;
                if(msg.get("content") instanceof List<?> blocks&&!blocks.isEmpty()){
                    StringJoiner out=new StringJoiner("\n");for(Object b:blocks)if(b instanceof Map<?,?> block&&"text".equals(block.get("type"))&&block.get("text") instanceof String s)out.add(s);
                    text=out.toString();
                }else text=first(msg.get("text"),msg.get("content"));
                pieces(text,member+" | "+title+" | conversation "+cid+" | message "+first(msg.get("uuid"),msg.get("id"),Integer.toString(i))+" ("+role+")",sink);
            }
        }else throw new IOException("Unrecognized conversation format");
    }
}
