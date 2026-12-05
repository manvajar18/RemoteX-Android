package com.remotex.app;

import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class DashboardActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        String server = getIntent().getStringExtra("server");
        TextView tv = findViewById(R.id.tvConnected);
        tv.setText("Connected to\n" + server);
    }
}