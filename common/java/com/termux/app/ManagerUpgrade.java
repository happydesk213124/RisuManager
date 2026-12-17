package com.termux.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.*;
import androidx.core.content.FileProvider;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;

final class ManagerUpgrade {
    static final String DEFAULT="happydesk213124/RisuManager";
    final Activity a;
    final String edition;
    final SharedPreferences pref;
    final Runnable refresh;
    final PackageInfo installed;
    String state="앱 업데이트",version="",url="",hash="",notes="";
    boolean working;
    long checked;
    ManagerUpgrade(Activity a,String edition,Runnable refresh){
        this.a=a;this.edition=edition;this.refresh=refresh;
        pref=a.getSharedPreferences("managerUpdate",0);
        try{installed=a.getPackageManager().getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    static String channel(String stored,String edition){
        return DEFAULT.equalsIgnoreCase(stored)?DEFAULT+"-"+edition:stored;
    }
    String repo(){return channel(pref.getString("repo",DEFAULT),edition);}
    static JSONObject latest(String source,String edition)throws Exception{
        if(source.equalsIgnoreCase(channel(DEFAULT,edition))){
            try{
                return RisuUpdate.readJson("https://github.com/"+source+"/releases/latest/download/latest.json");
            }catch(Exception unavailable){
                // Older or manually published releases may only have an APK.
            }
        }
        return RisuUpdate.github(source+"/releases/latest");
    }
    boolean available(){return !url.isEmpty();}
    String title(){return working?state:available()?"앱 업데이트 · "+version:"앱 업데이트";}
    static boolean validRepo(String s){return s.matches("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,99}");}
    static String asset(String edition,String version){return "RisuManager-"+edition+"-"+version+".apk";}
    void check(boolean show){
        if(working || (!show && System.currentTimeMillis()-checked<900000))return;
        working=true;state="앱 버전 확인 중";checked=System.currentTimeMillis();
        String source=repo();
        new Thread(()->{
            String message="등록된 릴리스 없음",next="",link="",digest="",body="";
            try{
                JSONObject r=latest(source,edition);
                if(r!=null){
                    String tag=r.getString("tag_name");
                    if(!RisuUpdate.numeric(tag))throw new IOException();
                    next=tag.replaceFirst("^v","");
                    body=RisuUpdate.releaseText(r.optString("body",""));
                    if(RisuUpdate.compare(next,installed.versionName)>0){
                        String name=asset(edition,next);
                        message="이 버전의 "+edition+" APK가 없습니다.";
                        JSONArray files=r.getJSONArray("assets");
                        for(int i=0;i<files.length();i++){
                            JSONObject file=files.getJSONObject(i);
                            if(!name.equals(file.getString("name")))continue;
                            digest=file.getString("digest");
                            String expected="https://github.com/"+source+"/releases/download/"+tag+"/"+name;
                            if(!digest.matches("sha256:[a-f0-9]{64}")||!expected.equals(file.getString("browser_download_url")))throw new IOException();
                            message="새 버전 "+next;link=expected;break;
                        }
                    }else message="최신 버전입니다.";
                }
            }catch(Exception e){message="GitHub 조회 실패 · 저장소와 네트워크를 확인하세요.";link="";}
            final String result=message,target=next,file=link,sha=digest,desc=body;
            a.runOnUiThread(()->{
                working=false;state=result;version=target;url=file;hash=sha;notes=desc;
                if(a.isDestroyed()||a.isFinishing())return;
                refresh.run();if(show)dialog();
            });
        },"ManagerCheck").start();
    }
    void dialog(){
        if(working){Toast.makeText(a,state,Toast.LENGTH_SHORT).show();return;}
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("Risu Manager "+edition+" · "+installed.versionName)
            .setMessage(state+"\n"+repo()+(available()?"\n\n서버를 중지한 뒤 설치하세요. 기존 앱은 삭제하지 마세요.\n\n"+notes:""))
            .setNegativeButton("닫기",null).setNeutralButton("배포 설정",(d,i)->settings());
        if(available())b.setPositiveButton("다운로드 및 설치",(d,i)->download());
        else b.setPositiveButton("다시 확인",(d,i)->check(true));
        b.show();
    }
    void settings(){
        EditText input=new EditText(a);input.setSingleLine(true);input.setText(repo());
        new AlertDialog.Builder(a).setTitle("GitHub 배포 저장소").setView(input)
            .setMessage("소유자/저장소 형식입니다. 설치된 앱과 서명이 같은 "+edition+" APK만 허용합니다.")
            .setNegativeButton("취소",null).setPositiveButton("저장",(d,i)->{
                String s=input.getText().toString().trim();
                if(!validRepo(s)){Toast.makeText(a,"저장소 주소를 확인하세요.",0).show();return;}
                pref.edit().putString("repo",s).apply();url="";check(true);
            }).show();
    }
    void download(){
        if(working||!available())return;
        if(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a).setMessage("이 앱의 설치 권한을 허용한 뒤 다시 다운로드를 눌러 주세요.")
                .setPositiveButton("설정",(d,i)->a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName()))))
                .setNegativeButton("취소",null).show();return;
        }
        working=true;state="APK 다운로드 중";refresh.run();
        new Thread(()->{
            File dir=new File(a.getCacheDir(),"manager-update");dir.mkdirs();
            File out=new File(dir,asset(edition,version));
            try{
                HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
                c.setConnectTimeout(12000);c.setReadTimeout(30000);
                MessageDigest md=MessageDigest.getInstance("SHA-256");
                try(InputStream in=c.getInputStream();OutputStream os=new FileOutputStream(out)){
                    byte[] buf=new byte[65536];int n,total=0;
                    while((n=in.read(buf))!=-1){
                        if((total+=n)>250000000)throw new IOException();
                        md.update(buf,0,n);os.write(buf,0,n);
                    }
                }finally{c.disconnect();}
                StringBuilder sum=new StringBuilder("sha256:");
                for(byte x:md.digest())sum.append(String.format(java.util.Locale.ROOT,"%02x",x&255));
                PackageInfo pkg=a.getPackageManager().getPackageArchiveInfo(out.getPath(),PackageManager.GET_SIGNATURES);
                if(!hash.contentEquals(sum)||pkg==null||!installed.packageName.equals(pkg.packageName)
                    ||!version.equals(pkg.versionName)||pkg.versionCode<=installed.versionCode||installed.signatures==null
                    ||installed.signatures.length==0||!Arrays.equals(installed.signatures,pkg.signatures))throw new IOException();
                Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".risu.updates",out);
                a.runOnUiThread(()->{
                    working=false;state="새 버전 "+version;if(a.isDestroyed())return;refresh.run();
                    try{a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
                    catch(Exception e){Toast.makeText(a,"설치 화면을 열 수 없습니다.",1).show();}
                });
            }catch(Exception e){
                out.delete();
                a.runOnUiThread(()->{working=false;state="다운로드 또는 APK 검증 실패";if(!a.isDestroyed()){refresh.run();Toast.makeText(a,state,1).show();}});
            }
        },"ManagerDownload").start();
    }
}
