package com.termux.app;

import android.net.Uri;
import org.json.JSONObject;
import java.io.*;
import java.net.*;

final class RisuUpdate {
    final String status, notes, link, tag;
    final boolean newer;
    final long checked=System.currentTimeMillis();

    RisuUpdate(String status,String notes,String link,String tag,boolean newer){
        this.status=status; this.notes=notes; this.link=link; this.tag=tag; this.newer=newer;
    }

    static String read(File file){
        try(BufferedReader in=new BufferedReader(new FileReader(file))){
            return contents(in).trim();
        }catch(IOException e){return "";}
    }

    private static String contents(Reader in)throws IOException{
        StringBuilder out=new StringBuilder();
        char[] buf=new char[4096];
        int count;
        while((count=in.read(buf))!=-1){
            if(out.length()+count>2000000)throw new IOException("response too large");
            out.append(buf,0,count);
        }
        return out.toString();
    }

    static boolean numeric(String v){return v.matches("v?[0-9]{1,9}([.][0-9]{1,9}){1,3}");}

    static String releaseText(String body){
        return body.trim().replaceAll("(?m)^#{1,6} +","")
            .replace("**","").replaceAll("(?m)^[-*] +","• ");
    }

    static int compare(String left,String right){
        String[] a=left.replaceFirst("^v","").split("[.]"), b=right.replaceFirst("^v","").split("[.]");
        for(int i=0;i<Math.max(a.length,b.length);i++){
            int x=i<a.length?Integer.parseInt(a[i]):0, y=i<b.length?Integer.parseInt(b[i]):0;
            if(x!=y)return Integer.compare(x,y);
        }
        return 0;
    }

    static JSONObject github(String endpoint)throws Exception{
        return readJson("https://api.github.com/repos/"+endpoint);
    }

    static JSONObject readJson(String url)throws Exception{
        HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();
        con.setRequestProperty("User-Agent","Risu-Manager-Android");
        con.setConnectTimeout(7000);
        con.setReadTimeout(9000);
        try{
            int code=con.getResponseCode();
            if(code==404 && url.endsWith("/releases/latest"))return null;
            if(code!=200)throw new IOException("HTTP "+code);
            try(Reader r=new InputStreamReader(con.getInputStream(),"UTF-8")){
                return new JSONObject(contents(r));
            }
        }finally{con.disconnect();}
    }

    static RisuUpdate check(String repo,File root,String branch,boolean post,boolean archive,File marker){
        String web="https://github.com/"+repo;
        try{
            String current="", sha="", head="";
            boolean bundled=false;
            if(archive)current=read(new File(root,"current"));
            else if(post){
                String installed=read(new File(root,"current"));
                bundled=!installed.endsWith("-apk");
                current=installed.replace("-apk","");
            }
            else{
                head=read(new File(root,".git/HEAD"));
                String saved=read(marker);
                sha=saved.split(" ")[0];
                if(saved.contains(" "))current=saved.substring(saved.indexOf(' ')+1);
                else try{current=new JSONObject(read(new File(root,"package.json"))).optString("version");}
                catch(Exception ignored){}
            }
            return remote(repo,branch,current,sha,head,post||archive,bundled);
        }catch(Exception e){
            return new RisuUpdate("버전 확인 실패","설치 정보를 확인해 주세요.",web,null,false);
        }
    }

    static RisuUpdate remote(String repo,String branch,String current,String sha,String head,boolean releaseOnly,boolean bundled){
        String web="https://github.com/"+repo;
        try{
            JSONObject rel=branch.isEmpty()?github(repo+"/releases/latest"):null;
            if(rel!=null){
                String target=rel.getString("tag_name");
                if(numeric(target)&&numeric(current)){
                    int diff=compare(target,current);
                    String label="v"+current.replaceFirst("^v","");
                    String status=diff>0?"새 버전  "+label+" → "+target:
                        diff==0?"최신 버전  "+label:"설치 버전 "+label+" · 최신 릴리스 "+target;
                    boolean convert=bundled && diff==0;
                    return new RisuUpdate(convert?label+" · 공식 APK 전환 가능":status,releaseText(rel.optString("body","")),
                        web+"/releases/tag/"+Uri.encode(target),target,diff>0 || convert);
                }
            }
            if(releaseOnly)throw new IOException("release");
            if(branch.isEmpty() && head.startsWith("ref: refs/heads/"))branch=head.substring("ref: refs/heads/".length());
            if(branch.isEmpty() || !sha.matches("[0-9a-f]{7,40}"))throw new IOException("branch");
            JSONObject commit=github(repo+"/commits/"+Uri.encode(branch));
            String latest=commit.getString("sha");
            boolean changed=!latest.startsWith(sha);
            String info=changed?"커밋 변경  "+sha.substring(0,7)+" → "+latest.substring(0,7):"최신 커밋  "+sha.substring(0,7);
            return new RisuUpdate(info,branch+"\n\n"+commit.getJSONObject("commit").getString("message"),
                web+(changed?"/compare/"+sha+"...":"/commit/")+latest,"",changed);
        }catch(Exception e){
            return new RisuUpdate("버전 확인 실패","네트워크 연결이나 GitHub 요청 한도를 확인한 뒤 상단의 ‘버전 확인’을 눌러 주세요.",web,null,false);
        }
    }
}
