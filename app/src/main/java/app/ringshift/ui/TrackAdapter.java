package app.ringshift.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;

import app.ringshift.R;
import app.ringshift.core.Track;

/** Список мелодий. */
final class TrackAdapter extends RecyclerView.Adapter<TrackAdapter.Holder> {
    interface Listener {
        void onPreview(Track t);

        void onSetNow(Track t);

        void onDelete(Track t);
    }

    private final Listener listener;
    private List<Track> items = new ArrayList<>();
    private String currentId;
    private String nextId;
    private String previewingId;
    private boolean enabled;

    TrackAdapter(Listener listener) {
        this.listener = listener;
    }

    @SuppressLint("NotifyDataSetChanged") // список короткий и меняется целиком
    void submit(List<Track> tracks, String currentId, String nextId, boolean enabled, String previewingId) {
        this.items = new ArrayList<>(tracks);
        this.currentId = currentId;
        this.nextId = nextId;
        this.enabled = enabled;
        this.previewingId = previewingId;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_track, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        final Track t = items.get(position);
        h.title.setText(t.title);
        String fmt = Format.format(t.mimeType);
        Context ctx = h.itemView.getContext();
        h.meta.setText(fmt.isEmpty()
                ? ctx.getString(R.string.track_meta_nofmt, Format.duration(t.durationMs), Format.size(t.sizeBytes))
                : ctx.getString(R.string.track_meta, fmt, Format.duration(t.durationMs), Format.size(t.sizeBytes)));
        boolean current = t.id.equals(currentId);
        h.card.setStrokeWidth(current ? Math.round(2 * ctx.getResources().getDisplayMetrics().density) : 0);
        if (current) {
            h.badge.setText(R.string.badge_current);
            h.badge.setVisibility(View.VISIBLE);
        } else if (t.id.equals(nextId)) {
            h.badge.setText(R.string.badge_next);
            h.badge.setVisibility(View.VISIBLE);
        } else {
            h.badge.setVisibility(View.GONE);
        }
        boolean previewing = t.id.equals(previewingId);
        h.preview.setIconResource(previewing ? R.drawable.ic_stop : R.drawable.ic_play);
        h.preview.setContentDescription(ctx.getString(previewing ? R.string.btn_stop : R.string.btn_preview));
        h.preview.setOnClickListener(v -> listener.onPreview(t));
        h.setNow.setEnabled(enabled && !current);
        h.setNow.setVisibility(current ? View.GONE : View.VISIBLE);
        h.setNow.setOnClickListener(v -> listener.onSetNow(t));
        h.delete.setOnClickListener(v -> listener.onDelete(t));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final TextView title;
        final TextView meta;
        final TextView badge;
        final MaterialButton preview;
        final View setNow;
        final View delete;

        Holder(@NonNull View v) {
            super(v);
            card = (MaterialCardView) v;
            title = v.findViewById(R.id.trackTitle);
            meta = v.findViewById(R.id.trackMeta);
            badge = v.findViewById(R.id.trackBadge);
            preview = v.findViewById(R.id.btnPreview);
            setNow = v.findViewById(R.id.btnSetNow);
            delete = v.findViewById(R.id.btnDelete);
        }
    }
}
