package com.example.mp3.ui.adapter;

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.R;
import com.example.mp3.util.ArtLoader;
import com.example.mp3.util.Ui;

import java.util.ArrayList;
import java.util.List;

/** Renders {@link Tile}s as square cards, round artist bubbles, grid cards or list rows. */
public class TileAdapter extends RecyclerView.Adapter<TileAdapter.VH> {

    public static final int CARD = 0, ARTIST = 1, GRID = 2, ROW = 3;

    private final int style;
    private final List<Tile> items = new ArrayList<>();

    public TileAdapter(int style) {
        this.style = style;
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setItems(List<Tile> t) {
        items.clear();
        items.addAll(t);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = style == ARTIST ? R.layout.item_artist : style == ROW ? R.layout.item_row : R.layout.item_card;
        View v = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
        if (style == GRID) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.setMarginEnd(0);
            lp.bottomMargin = Ui.dp(parent.getContext(), 18);
            v.setLayoutParams(lp);
        }
        if (style == ARTIST && parent instanceof RecyclerView
                && ((RecyclerView) parent).getLayoutManager() instanceof androidx.recyclerview.widget.GridLayoutManager) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.setMarginEnd(Ui.dp(parent.getContext(), 10));
            lp.bottomMargin = Ui.dp(parent.getContext(), 18);
            View art = v.findViewById(R.id.art);
            art.getLayoutParams().width = Ui.dp(parent.getContext(), 96);
            art.getLayoutParams().height = Ui.dp(parent.getContext(), 96);
        }
        if (style != ROW) Ui.pressable(v);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Tile t = items.get(position);
        h.title.setText(t.title);
        h.subtitle.setText(t.subtitle);
        h.subtitle.setVisibility(t.subtitle == null || t.subtitle.isEmpty() ? View.GONE : View.VISIBLE);
        if (t.icon != 0) {
            h.art.setTag(R.id.art_key, null);
            h.art.setImageBitmap(ArtLoader.generated(t.gradientSeed, 160));
            if (h.icon != null) {
                h.icon.setVisibility(View.VISIBLE);
                h.icon.setImageResource(t.icon);
            }
        } else {
            if (h.icon != null) h.icon.setVisibility(View.GONE);
            ArtLoader.load(h.art, t.cover, style == ROW ? 160 : 400);
        }
        if (h.vinyl != null) {
            String seed = t.icon != 0 ? t.gradientSeed : t.cover != null ? t.cover.album : null;
            h.vinyl.setLabelColor(ArtLoader.colorsFor(seed)[0]);
        }
        if (h.badge != null) {
            h.badge.setVisibility(t.badge == null ? View.GONE : View.VISIBLE);
            h.badge.setText(t.badge);
        }
        if (h.play != null) {
            h.play.setVisibility(t.onPlay == null ? View.GONE : View.VISIBLE);
            h.play.setOnClickListener(v -> {
                Ui.bounce(v);
                if (t.onPlay != null) t.onPlay.run();
            });
        }
        h.itemView.setOnClickListener(v -> {
            if (t.onClick != null) t.onClick.run();
        });
        h.itemView.setOnLongClickListener(v -> {
            if (t.onLongClick == null) return false;
            Ui.haptic(v);
            t.onLongClick.run();
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView art, icon, play;
        final TextView title, subtitle, badge;
        final com.example.mp3.ui.view.MiniVinylView vinyl;

        VH(View v) {
            super(v);
            vinyl = v.findViewById(R.id.vinyl);
            art = v.findViewById(R.id.art);
            icon = v.findViewById(R.id.icon);
            play = v.findViewById(R.id.play);
            title = v.findViewById(R.id.title);
            subtitle = v.findViewById(R.id.subtitle);
            badge = v.findViewById(R.id.badge);
        }
    }
}
