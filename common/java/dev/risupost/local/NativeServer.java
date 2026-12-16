package dev.risupost.local;

import android.system.Os;
import android.system.OsConstants;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

// app_process entry point. The class and native method names are part of RisuPost's JNI ABI.
public final class NativeServer {
    private static native int start(String dataDir, String appRoot, String zip, long offset,
                                    long length, int port, String shellToken, String name);
    private static native boolean stop(long timeoutMs);

    private static void metadata(String file, String abi) throws Exception {
        StringBuilder json = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = r.readLine()) != null) json.append(line);
        }
        JSONObject release = new JSONObject(json.toString());
        String tag = release.getString("tag_name");
        if (!tag.matches("v[0-9]+(\\.[0-9]+)+")) throw new IOException("지원하지 않는 버전 이름");
        String suffix = abi.equals("x86_64") ? "_android_x86_64-emulator.apk" : "_android_arm64.apk";
        JSONArray assets = release.getJSONArray("assets");
        for (int i=0; i<assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.getString("name");
            if (!name.endsWith(suffix) || !name.matches("[A-Za-z0-9_.-]+")) continue;
            String digest = asset.getString("digest");
            if (!digest.matches("sha256:[a-f0-9]{64}")) throw new IOException("공식 APK 해시 누락");
            String url = "https://github.com/skylight0331/RisuPost/releases/download/"+tag+"/"+name;
            if (!url.equals(asset.getString("browser_download_url"))) throw new IOException("배포 주소 불일치");
            try (PrintWriter out = new PrintWriter(file+".info","UTF-8")) {
                out.println(tag.substring(1));
                out.println(url);
                out.println(digest.substring(7));
                if (out.checkError()) throw new IOException("버전 정보 저장 실패");
            }
            return;
        }
        throw new IOException("해당 기기의 공식 APK가 없습니다.");
    }

    private static void extract(ZipFile apk, String name, File dest) throws Exception {
        ZipEntry item=apk.getEntry(name);
        if (item==null || item.getSize()<=0 || item.getSize()>512L*1024*1024)
            throw new IOException("APK 파일 구성 변경: "+name);
        try (InputStream in=apk.getInputStream(item); FileOutputStream out=new FileOutputStream(dest)) {
            // Keep only the already-open extraction descriptor writable.
            if (name.endsWith(".so")) Os.fchmod(out.getFD(),0400);
            byte[] buffer=new byte[65536];
            int n;
            while ((n=in.read(buffer))!=-1) out.write(buffer,0,n);
            out.getFD().sync();
        }
        if (dest.length()!=item.getSize()) throw new IOException("파일 추출 실패: "+name);
    }

    private static void unpack(String dir,String abi,String expected) throws Exception {
        File apkFile=new File(dir,"release.apk");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(apkFile)){
            byte[] b=new byte[65536];
            int n;
            while((n=in.read(b))!=-1) sha.update(b,0,n);
        }
        StringBuilder digest=new StringBuilder();
        for(byte b:sha.digest()) digest.append(String.format(java.util.Locale.ROOT,"%02x",b & 255));
        if(!digest.toString().equals(expected)) throw new IOException("APK SHA-256 불일치");
        try(ZipFile apk=new ZipFile(apkFile)){
            extract(apk,"lib/"+abi+"/librisupost_android.so",new File(dir,"librisupost_android.so"));
            extract(apk,"assets/payload.zip",new File(dir,"payload.zip"));
        }
        System.out.println("공식 APK 해시 확인 및 서버·웹 화면 추출 완료");
    }

    private static void check(int port,String path,String marker) throws IOException {
        HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:"+port+path).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(5000);
        c.setReadTimeout(10000);
        c.setInstanceFollowRedirects(false);
        try {
            if(c.getResponseCode()!=200) throw new IOException("HTTP "+c.getResponseCode()+" "+path);
            try(BufferedReader in=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"))){
                String line;
                while((line=in.readLine())!=null) if(line.contains(marker)) return;
            }
            throw new IOException("서버 응답 확인 실패 "+path);
        } finally {c.disconnect();}
    }

    private static void serve(String dir,String data,int port,boolean probe) throws Exception {
        File library=new File(dir,"librisupost_android.so");
        String path=library.getAbsolutePath();
        int mode=Os.lstat(path).st_mode;
        if(!OsConstants.S_ISREG(mode)) throw new IOException("서버 라이브러리 파일을 확인하세요.");
        // v0.120.0 could leave a writable library in an already installed release.
        if((mode & 0222)!=0) Os.chmod(path,0400);
        if(library.canWrite() || !library.canRead())
            throw new IOException("서버 라이브러리를 읽기 전용으로 설정하지 못했습니다.");
        System.load(path);
        // Empty shell token keeps the standalone browser login flow.
        int bound=start(data,dir,dir+"/payload.zip",0,-1,port,"","");
        if(bound<=0) throw new IOException("서버 시작 실패");
        try {
            if(probe){
                check(bound,"/","__NODE__");
                check(bound,"/api/test_auth","status");
                System.out.println("임시 서버의 웹 화면과 인증 API 확인 완료");
            }else{
                System.out.println("RisuPost  http://127.0.0.1:"+bound+"  /  Ctrl+C로 종료");
                String signal=System.getenv("RISU_LITE_STOP");
                if(signal==null) waitForInput();
                else {
                    Thread reader=new Thread(NativeServer::waitForInput);
                    reader.setDaemon(true);
                    reader.start();
                    File file=new File(signal);
                    while(reader.isAlive() && !file.exists())reader.join(300);
                }
            }
        } finally {
            if(!stop(30000)) throw new IOException("서버 종료 시간 초과");
            System.out.println("RisuPost 저장 및 종료 완료");
        }
    }

    private static void waitForInput(){
        try {
            int ch;
            while((ch=System.in.read())!=-1 && ch!=3 && ch!=4) {}
        } catch(IOException ignored) {}
    }

    public static void main(String[] args) {
        try {
            switch(args[0]){
                case "meta": metadata(args[1],args[2]); break;
                case "extract": unpack(args[1],args[2],args[3]); break;
                case "test": serve(args[1],args[2],0,true); break;
                case "run": serve(args[1],args[2],Integer.parseInt(args[3]),false); break;
                default: throw new IllegalArgumentException("unknown command");
            }
        } catch(Throwable e) {
            e.printStackTrace(System.err);
            System.exit(1);
        }
    }
}
