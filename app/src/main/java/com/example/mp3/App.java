package com.example.mp3;

import android.app.Application;

import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.player.MusicService;
import com.example.mp3.player.PlaybackManager;

public class App extends Application {

    public static final int[] ACCENTS = {R.style.Accent_Violet, R.style.Accent_Green, R.style.Accent_Ocean,
            R.style.Accent_Sunset, R.style.Accent_Rose, R.style.Accent_Gold};
    public static final int[] ACCENT_COLORS = {0xFFF5A524, 0xFFE0785A, 0xFFE2C07A, 0xFFB5C47E, 0xFF9DB8D6, 0xFFEBA898};
    public static final String[] ACCENT_NAMES = {"Hổ phách", "Đỏ son", "Đồng thau", "Xanh rêu", "Xanh chàm", "Hồng phấn"};

    @Override
    public void onCreate() {
        super.onCreate();
        LibraryStore.init(this);
        MusicRepository.init(this);
        PlaybackManager.init(this);
        MusicService.createChannel(this);
    }
}
