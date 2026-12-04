package com.example.mp3.ui.adapter;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/** Wraps a single, pre-built view so it can be used as a header inside a ConcatAdapter. */
public class ViewAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private final View view;
    private boolean visible = true;

    public ViewAdapter(View view) {
        this.view = view;
    }

    public void setVisible(boolean v) {
        if (v == visible) return;
        visible = v;
        if (v) notifyItemInserted(0);
        else notifyItemRemoved(0);
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        if (view.getLayoutParams() == null) {
            view.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return new RecyclerView.ViewHolder(view) {
        };
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
    }

    @Override
    public int getItemViewType(int position) {
        return System.identityHashCode(view);
    }

    @Override
    public int getItemCount() {
        return visible ? 1 : 0;
    }
}
