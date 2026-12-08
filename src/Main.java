import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class Main {
 static class Laundry { String name,type; int number; Laundry(String n,String t,int x){name=n;type=t;number=x;} }
 static List<Laundry> records=new ArrayList<>();
 public static void main(String[] args)throws Exception{
  int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
  HttpServer s=HttpServer.create(new InetSocketAddress("0.0.0.0", port),0);
  s.createContext("/api/machines",Main::machines); s.createContext("/api/register",Main::register);
  s.createContext("/api/ping",Main::ping); s.createContext("/api/collect",Main::collect);
  s.createContext("/",Main::staticFiles); s.start();
  System.out.println("LaundryPing server started on port " + port + " (stop with Ctrl+C)");
 }
 static Laundry find(String t,int n){for(Laundry x:records)if(x.type.equalsIgnoreCase(t)&&x.number==n)return x;return null;}
 static Map<String,String> form(HttpExchange e)throws IOException{
  String b=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8); Map<String,String> m=new HashMap<>();
  for(String p:b.split("&")){String[] a=p.split("=",2);if(a.length==2)m.put(URLDecoder.decode(a[0],StandardCharsets.UTF_8),URLDecoder.decode(a[1],StandardCharsets.UTF_8));}return m;
 }
 static int num(Map<String,String> m){try{return Integer.parseInt(m.getOrDefault("number","0"));}catch(Exception e){return 0;}}
 static String esc(String x){return x.replace("\\","\\\\").replace("\"","\\\"").replace("\n"," ").replace("\r"," ");}
 static void json(HttpExchange e,int c,String b)throws IOException{byte[] a=b.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");e.sendResponseHeaders(c,a.length);e.getResponseBody().write(a);e.close();}
 static void machines(HttpExchange e)throws IOException{
  StringBuilder b=new StringBuilder("[");boolean first=true;
  for(String t:new String[]{"Washer","Dryer"})for(int n=1;n<=4;n++){Laundry x=find(t,n);if(!first)b.append(",");first=false;b.append("{\"type\":\"").append(t).append("\",\"number\":").append(n).append(",\"occupied\":").append(x!=null).append(",\"name\":\"").append(x==null?"":esc(x.name)).append("\"}");}
  json(e,200,b.append("]").toString());
 }
 static void register(HttpExchange e)throws IOException{
  Map<String,String> m=form(e);String name=m.getOrDefault("name","").trim(),t=m.getOrDefault("type","");int n=num(m);
  if(name.isEmpty()||!(t.equals("Washer")||t.equals("Dryer"))||n<1||n>4){json(e,400,"{\"message\":\"Enter a name and choose a valid machine.\"}");return;}
  if(find(t,n)!=null){json(e,409,"{\"message\":\"That machine is already occupied.\"}");return;}
  records.add(new Laundry(name,t,n));json(e,200,"{\"message\":\"Laundry registered successfully!\"}");
 }
 static void ping(HttpExchange e)throws IOException{Map<String,String>m=form(e);Laundry x=find(m.getOrDefault("type",""),num(m));json(e,x==null?404:200,"{\"message\":\""+(x==null?"This machine is available. Nobody to ping!":"PING SENT! Reminder for "+esc(x.name)+": please collect your laundry.")+"\"}");}
 static void collect(HttpExchange e)throws IOException{Map<String,String>m=form(e);Laundry x=find(m.getOrDefault("type",""),num(m));if(x==null){json(e,404,"{\"message\":\"This machine is already available.\"}");return;}records.remove(x);json(e,200,"{\"message\":\"Laundry collected. Machine is now available!\"}");}
 static void staticFiles(HttpExchange e)throws IOException{
  String p=e.getRequestURI().getPath();if(p.equals("/"))p="/index.html";Path root=Paths.get("public").toAbsolutePath().normalize(),f=root.resolve(p.substring(1)).normalize();
  if(!f.startsWith(root)||!Files.exists(f)||Files.isDirectory(f)){e.sendResponseHeaders(404,-1);e.close();return;}
  String ct=p.endsWith(".css")?"text/css; charset=utf-8":p.endsWith(".js")?"application/javascript; charset=utf-8":"text/html; charset=utf-8";
  byte[] b=Files.readAllBytes(f);e.getResponseHeaders().set("Content-Type",ct);e.sendResponseHeaders(200,b.length);e.getResponseBody().write(b);e.close();
 }
}
