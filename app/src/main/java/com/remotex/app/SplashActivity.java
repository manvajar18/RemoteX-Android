package com.remotex.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

@SuppressLint("CustomSplashScreen")
public class SplashActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        final boolean paired = new TokenStore(this).isPaired();

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Class<?> next = paired ? DashboardActivity.class : PairingActivity.class;
            startActivity(new Intent(SplashActivity.this, next));
            finish();
        }, 1200);
    }
}