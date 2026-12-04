package com.example.mp3.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.Sources;
import com.example.mp3.model.Group;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.adapter.Tile;
import com.example.mp3.ui.adapter.TileAdapter;
import com.example.mp3.util.Ui;

import java.util.ArrayList;
import java.util.List;

/** Shared helpers for building scrolling, sectioned screens. */
public abstract class BaseFragment extends Fragment {

    protected MainActivity main() {
        return (MainActivity) requireActivity();
    }

    protected View sectionTitle(ViewGroup parent, String caption, String title, String action, Runnable onAction) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.view_section_title, parent, false);
        TextView cap = v.findViewById(R.id.caption);
        if (caption != null) {
            cap.setVisibility(View.VISIBLE);
            cap.setText(caption);
        }
        ((TextView) v.findViewById(R.id.title)).setText(title);
        TextView act = v.findViewById(R.id.action);
        if (action != null && onAction != null) {
            act.setVisibility(View.VISIBLE);
            act.setText(action);
            act.setOnClickListener(x -> onAction.run());
        }
        parent.addView(v);
        return v;
    }

    /** Small caps label with a brass hairline underneath (e.g. "DUYỆT TÌM ........ 6 NGĂN"). */
    protected View labelRule(ViewGroup parent, String left, String right) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.view_label_rule, parent, false);
        ((TextView) v.findViewById(R.id.left)).setText(left);
        ((TextView) v.findViewById(R.id.right)).setText(right == null ? "" : right);
        parent.addView(v);
        return v;
    }

    protected RecyclerView hList(ViewGroup parent, RecyclerView.Adapter<?> adapter) {
        RecyclerView rv = new RecyclerView(parent.getContext());
        rv.setLayoutManager(new LinearLayoutManager(parent.getContext(), RecyclerView.HORIZONTAL, false));
        rv.setPadding(Ui.dp(parent.getContext(), 20), 0, Ui.dp(parent.getContext(), 6), 0);
        rv.setClipToPadding(false);
        rv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rv.setAdapter(adapter);
        rv.setLayoutAnimation(AnimationUtils.loadLayoutAnimation(parent.getContext(), R.anim.layout_rise));
        parent.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return rv;
    }

    protected RecyclerView tileRow(ViewGroup parent, int style, List<Tile> tiles) {
        TileAdapter a = new TileAdapter(style);
        a.setItems(tiles);
        return hList(parent, a);
    }

    protected View notice(ViewGroup parent, int icon, String title, String sub, String button, Runnable onClick) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.view_notice, parent, false);
        ((android.widget.ImageView) v.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) v.findViewById(R.id.title)).setText(title);
        ((TextView) v.findViewById(R.id.subtitle)).setText(sub);
        com.google.android.material.button.MaterialButton b = v.findViewById(R.id.button);
        if (button == null) b.setVisibility(View.GONE);
        else {
            b.setText(button);
            b.setOnClickListener(x -> onClick.run());
        }
        parent.addView(v);
        return v;
    }

    /** Song tiles that start playback of the whole list from the tapped song. */
    protected List<Tile> songTiles(List<Song> songs, String source, int max) {
        List<Tile> out = new ArrayList<>();
        for (int i = 0; i < Math.min(max, songs.size()); i++) {
            final int k = i;
            Song s = songs.get(i);
            Tile t = new Tile(s.title, s.artist, s);
            t.click(() -> PlaybackManager.get().playQueue(songs, k, source));
            t.longClick(() -> main().showOptions(s));
            out.add(t);
        }
        return out;
    }

    protected List<Tile> albumTiles(List<Group> albums, int max) {
        List<Tile> out = new ArrayList<>();
        for (int i = 0; i < Math.min(max, albums.size()); i++) {
            Group g = albums.get(i);
            Tile t = new Tile(g.title, g.subtitle, g.cover());
            t.click(() -> main().openSource(Sources.ALBUM, g.key));
            t.play(() -> PlaybackManager.get().playQueue(g.songs, 0, g.title));
            out.add(t);
        }
        return out;
    }

    protected List<Tile> artistTiles(List<Group> artists, int max) {
        List<Tile> out = new ArrayList<>();
        for (int i = 0; i < Math.min(max, artists.size()); i++) {
            Group g = artists.get(i);
            Tile t = new Tile(g.title, g.songs.size() + " bài hát", g.cover());
            t.click(() -> main().openSource(Sources.ARTIST, g.key));
            out.add(t);
        }
        return out;
    }
}
