package com.hatch.mwkeymapper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** 자동 업데이트 설치 결과를 받아 처리합니다. */
public class UpdateReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        switch (status) {
            case PackageInstaller.STATUS_SUCCESS:
                Toast.makeText(context, "MW 키매퍼 업데이트 완료!", Toast.LENGTH_LONG).show();
                break;
            case PackageInstaller.STATUS_PENDING_USER_ACTION: {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirm);
                } else {
                    Toast.makeText(context, "업데이트 설치 확인이 필요합니다.",
                            Toast.LENGTH_LONG).show();
                }
                break;
            }
            default:
                Toast.makeText(context,
                        "업데이트 실패" + (message != null ? ": " + message : ""),
                        Toast.LENGTH_LONG).show();
                break;
        }
    }
}
