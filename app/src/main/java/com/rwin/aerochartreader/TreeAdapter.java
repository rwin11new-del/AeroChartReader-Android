package com.rwin.aerochartreader;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * 可展开树形目录的扁平化 RecyclerView 适配器。
 * 可见性/展开状态由 ChartNode.visible / ChartNode.expanded 控制（与 C# 版搜索过滤逻辑一致）。
 */
public class TreeAdapter extends RecyclerView.Adapter<TreeAdapter.VH> {

    public interface OnNodeClicked {
        void onNodeClicked(ChartNode node);
    }

    private static class Row {
        final ChartNode node;
        final int depth;

        Row(ChartNode node, int depth) {
            this.node = node;
            this.depth = depth;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final OnNodeClicked listener;
    private ChartNode selectedNode;

    public int textColor = Color.parseColor("#333333");
    public int selectedBgColor = Color.parseColor("#D6EBFF");

    public TreeAdapter(OnNodeClicked listener) {
        this.listener = listener;
    }

    public void setTree(List<ChartNode> roots) {
        rows.clear();
        for (ChartNode r : roots) addVisible(r, 0);
        notifyDataSetChanged();
    }

    private void addVisible(ChartNode node, int depth) {
        if (!node.visible) return;
        rows.add(new Row(node, depth));
        if (node.isFolder && node.expanded) {
            for (ChartNode c : node.children) addVisible(c, depth + 1);
        }
    }

    public void setSelected(ChartNode node) {
        selectedNode = node;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_tree_node, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Row row = rows.get(position);
        holder.tv.setText(row.node.searchText());
        int indentPx = (int) (10 * holder.tv.getResources().getDisplayMetrics().density)
                + row.depth * (int) (14 * holder.tv.getResources().getDisplayMetrics().density);
        int padV = (int) (6 * holder.tv.getResources().getDisplayMetrics().density);
        int padEnd = (int) (8 * holder.tv.getResources().getDisplayMetrics().density);
        holder.tv.setPadding(indentPx, padV, padEnd, padV);
        holder.tv.setTextColor(textColor);
        holder.tv.setBackgroundColor(row.node == selectedNode ? selectedBgColor : Color.TRANSPARENT);
        holder.tv.setOnClickListener(v -> listener.onNodeClicked(row.node));
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView tv;

        VH(@NonNull View itemView) {
            super(itemView);
            tv = itemView.findViewById(R.id.nodeText);
        }
    }
}