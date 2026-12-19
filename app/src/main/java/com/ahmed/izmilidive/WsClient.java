package com.ahmed.izmilidive;
import android.util.Base64;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.net.ssl.SSLSocketFactory;

// Minimal WebSocket client (no libraries): TLS socket + HTTP upgrade + frames.
public class WsClient {
    public interface Listener {
        void onMessage(String text);
        void onClosed(String why);
    }
    private final String url, token;
    private final Listener listener;
    private Socket socket;
    private OutputStream out;
    private volatile boolean open = false;
    private final SecureRandom rnd = new SecureRandom();

    public WsClient(String url, String token, Listener listener){
        this.url=url; this.token=token; this.listener=listener;
    }
    public boolean isOpen(){ return open; }

    public void connect() throws Exception {
        URI u = new URI(url);
        boolean tls = "wss".equalsIgnoreCase(u.getScheme());
        int port = u.getPort()>0 ? u.getPort() : (tls?443:80);
        socket = tls ? SSLSocketFactory.getDefault().createSocket(u.getHost(), port)
                     : new Socket(u.getHost(), port);
        socket.setSoTimeout(70000);
        socket.setTcpNoDelay(true);
        out = socket.getOutputStream();
        InputStream in = new BufferedInputStream(socket.getInputStream());
        byte[] keyBytes = new byte[16]; rnd.nextBytes(keyBytes);
        String key = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
        String path = (u.getRawPath()==null||u.getRawPath().isEmpty()?"/":u.getRawPath())
            + (u.getRawQuery()!=null ? "?"+u.getRawQuery() : "");
        String req = "GET "+path+" HTTP/1.1\r\n"
            + "Host: "+u.getHost()+(u.getPort()>0?":"+u.getPort():"")+"\r\n"
            + "Upgrade: websocket\r\nConnection: Upgrade\r\n"
            + "Sec-WebSocket-Key: "+key+"\r\nSec-WebSocket-Version: 13\r\n"
            + "x-izmili-token: "+token+"\r\n\r\n";
        out.write(req.getBytes(StandardCharsets.UTF_8)); out.flush();
        // read handshake headers
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched=0; int c;
        while((c=in.read())!=-1){
            head.write(c);
            if(c=='\r' || c=='\n'){ matched++; if(matched==4) break; }
            else matched=0;
            if(head.size()>8192) throw new Exception("handshake too big");
        }
        String headers = head.toString("UTF-8");
        if(!headers.contains(" 101")) throw new Exception("upgrade refused: "+headers.split("\r\n")[0]);
        open = true;
        readLoop(in);
    }

    private void readLoop(InputStream in) throws Exception {
        ByteArrayOutputStream frag = new ByteArrayOutputStream();
        while(open){
            int b0 = in.read(); if(b0==-1) break;
            int b1 = in.read(); if(b1==-1) break;
            boolean fin = (b0 & 0x80)!=0;
            int opcode = b0 & 0x0F;
            boolean masked = (b1 & 0x80)!=0;
            long len = b1 & 0x7F;
            if(len==126) len = (in.read()<<8) | in.read();
            else if(len==127){ len=0; for(int i=0;i<8;i++) len=(len<<8)|in.read(); }
            byte[] mask = new byte[4];
            if(masked){ readFully(in,mask); }
            byte[] payload = new byte[(int)len];
            readFully(in,payload);
            if(masked) for(int i=0;i<payload.length;i++) payload[i]^=mask[i%4];
            if(opcode==8){ break; }                       // close
            else if(opcode==9){ sendFrame(0xA,payload); } // ping -> pong
            else if(opcode==10){ /* pong */ }
            else if(opcode==1 || opcode==2 || opcode==0){
                frag.write(payload);
                if(fin){
                    String text = frag.toString("UTF-8");
                    frag.reset();
                    listener.onMessage(text);
                }
            }
        }
        open=false;
        listener.onClosed("socket closed");
    }
    private void readFully(InputStream in, byte[] buf) throws Exception {
        int off=0;
        while(off<buf.length){
            int n=in.read(buf,off,buf.length-off);
            if(n==-1) throw new Exception("eof");
            off+=n;
        }
    }
    public synchronized void send(String text){
        if(!open) return;
        try{ sendFrame(1, text.getBytes(StandardCharsets.UTF_8)); }
        catch(Exception e){ open=false; }
    }
    private void sendFrame(int opcode, byte[] payload) throws Exception {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(0x80 | opcode);
        byte[] mask = new byte[4]; rnd.nextBytes(mask);
        int len = payload.length;
        if(len<126) f.write(0x80|len);
        else if(len<65536){ f.write(0x80|126); f.write(len>>8); f.write(len); }
        else { f.write(0x80|127); for(int i=7;i>=0;i--) f.write((int)((long)len>>(8*i))&0xFF); }
        f.write(mask);
        for(int i=0;i<len;i++) f.write(payload[i]^mask[i%4]);
        out.write(f.toByteArray()); out.flush();
    }
    public void close(){
        open=false;
        try{ if(socket!=null) socket.close(); }catch(Exception ignored){}
    }
}
