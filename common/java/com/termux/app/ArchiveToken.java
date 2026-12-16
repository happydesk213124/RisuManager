package com.termux.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class ArchiveToken {
    static final String MISSING="토큰이 없습니다. 아카센을 한 번 실행하고 다시 확인하세요.";
    static final String ERROR="아카센 토큰을 읽지 못했습니다. 설치 경로와 권한을 확인하세요.";

    static String read(String home) throws IOException {
        File file=new File(home,"ArchiveCenter2@local/data/token.txt");
        if(!file.getCanonicalFile().equals(new File(new File(home).getCanonicalFile(),"ArchiveCenter2@local/data/token.txt")))
            throw new IOException();
        if(!file.exists())return "";
        if(!file.isFile()||file.length()>180)throw new IOException();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(file),StandardCharsets.UTF_8))){
            String token=reader.readLine();
            if(reader.readLine()!=null)throw new IOException();
            return token==null?"":token.trim();
        }
    }

    static void local(Activity a,String home){
        try{show(a,read(home));}
        catch(IOException|SecurityException e){Toast.makeText(a,ERROR,Toast.LENGTH_LONG).show();}
    }

    static void show(Activity a,String value){
        if(a.isFinishing()||a.isDestroyed())return;
        if(value.isEmpty()){Toast.makeText(a,MISSING,Toast.LENGTH_LONG).show();return;}
        String note="\n\n리스 → 아카센 → 연결의 토큰 칸에 붙여넣으세요. 다른 사람과 공유하지 마세요.";
        String hidden="●●●●●●●●●●●●";
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("아카센 접속 토큰")
            .setMessage(hidden+note).setNeutralButton("보기",null).setNegativeButton("닫기",null)
            .setPositiveButton("토큰 복사",(d,i)->{
                ClipData clip=ClipData.newPlainText("아카센 토큰",value);
                if(Build.VERSION.SDK_INT>=24){
                    PersistableBundle extras=new PersistableBundle();
                    extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
                    clip.getDescription().setExtras(extras);
                }
                ((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(clip);
                Toast.makeText(a,"토큰을 복사했습니다.",Toast.LENGTH_SHORT).show();
            }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            boolean reveal=!v.isSelected();
            v.setSelected(reveal);
            dialog.setMessage((reveal?value:hidden)+note);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setText(reveal?"숨기기":"보기");
        });
    }
}
