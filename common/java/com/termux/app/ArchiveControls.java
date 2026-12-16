package com.termux.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.function.Consumer;
import android.app.AlertDialog;

final class ArchiveControls {
    // A separate session also works when the original terminal disappeared.
    static final String ID="@ac-stop", ACTION="ac-stop";

    static void connection(Activity a,String version,String url,Consumer<String> browse,Runnable token){
        LinearLayout box=new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        addGuide(a,box,version,url,browse,token);
        new AlertDialog.Builder(a).setTitle("아카센 연결").setView(box).setNegativeButton("닫기",null).show();
    }

    static void addGuide(Activity a,LinearLayout box,String version,String url,Consumer<String> browse,Runnable token){
        Button button=new Button(a);
        button.setText("JS 연결 안내");
        button.setOnClickListener(v->guide(a,version,url,browse));
        box.addView(button);
        Button copy=new Button(a);
        copy.setText("토큰 확인·복사");
        copy.setOnClickListener(v->token.run());
        box.addView(copy);
    }

    static void guide(Activity a,String version,String url,Consumer<String> browse){
        AlertDialog.Builder help=new AlertDialog.Builder(a).setTitle("아카센 연결"+(RisuUpdate.numeric(version)?" · v"+version:""))
            .setMessage("1. JS 다운로드 후 리스 → 플러그인 → ＋에서 archive-center-2.js를 등록하세요.\n\n"+
                "2. 채팅 ≡ → Archive Center 2 → 연결에서 주소를 입력하세요.\n"+url+
                "\n\n3. 접속 토큰이 필요하면 이전 화면의 ‘토큰 확인·복사’를 누르세요. 토큰과 백업은 공유하지 마세요.\n\n"+
                "리스에 설치된 JS 버전은 리스 플러그인 화면에서 별도로 확인하세요.")
            .setNegativeButton("닫기",null);
        if(RisuUpdate.numeric(version))
            help.setPositiveButton("JS 다운로드",(d,i)->browse.accept("https://github.com/Flazer31/archive-center-2/releases/download/v"+version+"/archive-center-2.js"));
        help.setNeutralButton("주소 복사",(d,i)->{
            ((android.content.ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("AC2",url));
            Toast.makeText(a,"아카센 주소를 복사했습니다.",Toast.LENGTH_SHORT).show();
        }).show();
    }

    static void confirm(Activity activity,Runnable stop){
        new AlertDialog.Builder(activity)
            .setTitle("아카센을 강제 중지할까요?")
            .setMessage("아카센 서버와 전용 MariaDB만 종료합니다. 다른 리스 서버와 Tailscale은 계속 실행됩니다.\n\n정상 종료를 기다린 뒤 응답이 없으면 강제로 종료합니다. 저장 중인 변경 사항은 사라질 수 있습니다.")
            .setNegativeButton("취소",null)
            .setPositiveButton("강제 중지",(dialog,which)->stop.run()).show();
    }
}
