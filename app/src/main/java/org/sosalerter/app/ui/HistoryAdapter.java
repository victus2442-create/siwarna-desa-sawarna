package org.sosalerter.app.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import org.sosalerter.app.EmergencyMapActivity;
import org.sosalerter.app.R;
import org.sosalerter.app.data.db.entity.EmergencySession;
import org.sosalerter.app.data.db.entity.LocationLog;
import org.sosalerter.app.data.db.entity.SmsLog;
import org.sosalerter.app.data.repository.EmergencyRepository;
import org.sosalerter.app.util.OfflineResolveQueue;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.HistoryViewHolder> {
    private List<EmergencySession> sessions = new ArrayList<>();
    private int expandedPosition = -1;
    private final EmergencyRepository repository;

    public HistoryAdapter(EmergencyRepository repository) {
        this.repository = repository;
    }

    public void setSessions(List<EmergencySession> sessions) {
        this.sessions = sessions;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public HistoryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_history, parent, false);
        return new HistoryViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull HistoryViewHolder holder, int position) {
        EmergencySession session = sessions.get(position);
        holder.itemView.setTag(session.getId());
        Context ctx = holder.itemView.getContext();

        if (session.isIncoming()) {
            String name = (session.getSenderName() != null && !session.getSenderName().isEmpty()) ? session.getSenderName() : "Warga";
            String rtPart = (session.getSenderRt() != null && !session.getSenderRt().isEmpty()) ? " (RT " + session.getSenderRt() + ")" : "";
            holder.tvTrigger.setText(name + rtPart);
            holder.ivSessionIcon.setImageResource(R.drawable.ic_sos);
            holder.ivSessionIcon.setColorFilter(ctx.getColor(R.color.panic_red));
        } else {
            String myRt = (session.getSenderRt() != null && !session.getSenderRt().isEmpty()) ? " (RT " + session.getSenderRt() + ")" : "";
            holder.tvTrigger.setText("Laporan Anda" + myRt);
            holder.ivSessionIcon.setImageResource(R.drawable.ic_shield);
            int iconColor = session.isResolved()
                    ? MaterialColors.getColor(
                            holder.ivSessionIcon,
                            androidx.appcompat.R.attr.colorPrimary,
                            ctx.getColor(R.color.accent_green))
                    : ctx.getColor(R.color.panic_red);
            holder.ivSessionIcon.setColorFilter(iconColor);
        }

        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id", "ID"));
        String headerTime = sdf.format(new Date(session.getStartTime()));
        String headerCategory = (session.getCategory() != null && !session.getCategory().isEmpty()) ? (" • " + session.getCategory()) : "";
        holder.tvTime.setText(headerTime + headerCategory);

        if (session.isResolved()) {
            holder.tvStatus.setText("SELESAI");
            holder.tvStatus.setTextColor(ctx.getColor(R.color.accent_green));
        } else {
            holder.tvStatus.setText("AKTIF");
            holder.tvStatus.setTextColor(ctx.getColor(R.color.panic_red));
        }

        final boolean isExpanded = (position == expandedPosition);
        holder.layoutDetails.setVisibility(isExpanded ? View.VISIBLE : View.GONE);

        holder.layoutHeader.setOnClickListener(v -> {
            int prevExpanded = expandedPosition;
            if (isExpanded) {
                expandedPosition = -1;
            } else {
                expandedPosition = holder.getAdapterPosition();
            }
            if (prevExpanded != -1) notifyItemChanged(prevExpanded);
            if (expandedPosition != -1) notifyItemChanged(expandedPosition);
        });

        if (isExpanded) {
            long duration = session.getDuration();
            if (duration <= 0 && session.getEndTime() > session.getStartTime()) {
                duration = (session.getEndTime() - session.getStartTime()) / 1000;
            }
            String durationText = duration > 0 ? "Durasi Darurat: " + duration + " detik" : "Status: Sedang Berlangsung";
            holder.tvDuration.setText(durationText);

            if (holder.btnMarkResolved != null) {
                if (!session.isIncoming() && !session.isResolved()) {
                    holder.btnMarkResolved.setVisibility(View.VISIBLE);
                    holder.btnMarkResolved.setOnClickListener(v -> {
                        long nowMs = System.currentTimeMillis();
                        long calcDur = Math.max(1L, (nowMs - session.getStartTime()) / 1000L);
                        session.setEndTime(nowMs);
                        session.setDuration(calcDur);
                        session.setResolved(true);
                        repository.updateSession(session);
                        if (session.getFirebaseKey() != null && !session.getFirebaseKey().isEmpty()) {
                            OfflineResolveQueue.enqueueAndFlush(v.getContext(), session.getFirebaseKey(), calcDur, nowMs);
                        }
                        notifyItemChanged(holder.getAdapterPosition());
                        Toast.makeText(v.getContext(), "Laporan ditandai Selesai (akan tersinkron otomatis saat ada sinyal).", Toast.LENGTH_SHORT).show();
                    });
                } else {
                    holder.btnMarkResolved.setVisibility(View.GONE);
                }
            }

            boolean hasInfo = (session.getSenderName() != null && !session.getSenderName().isEmpty())
                    || (session.getLatitude() != 0.0 && session.getLongitude() != 0.0);
            if (hasInfo) {
                holder.cardWargaInfo.setVisibility(View.VISIBLE);
                String displayName = (session.getSenderName() != null && !session.getSenderName().isEmpty())
                        ? session.getSenderName() : "Laporan Anda";
                StringBuilder sb = new StringBuilder();
                sb.append("Pelapor: ").append(displayName);
                if (session.getSenderRt() != null && !session.getSenderRt().isEmpty()) {
                    sb.append(" (RT ").append(session.getSenderRt()).append(")\n");
                } else {
                    sb.append("\n");
                }
                if (session.getSenderAddress() != null && !session.getSenderAddress().isEmpty()) {
                    sb.append("Alamat: ").append(session.getSenderAddress()).append("\n");
                }
                if (session.getSenderPhone() != null && !session.getSenderPhone().isEmpty()) {
                    sb.append("No. HP: ").append(session.getSenderPhone()).append("\n");
                }
                if (session.getCategory() != null && !session.getCategory().isEmpty()) {
                    sb.append("Kategori: ").append(session.getCategory()).append("\n");
                }
                if (session.getLatitude() != 0.0 && session.getLongitude() != 0.0) {
                    sb.append("Koordinat: ").append(String.format(Locale.US, "%.7f, %.7f", session.getLatitude(), session.getLongitude()));
                }
                holder.tvWargaDetails.setText(sb.toString().trim());

                if ((session.getLatitude() != 0.0 && session.getLongitude() != 0.0)
                        || (session.getFirebaseKey() != null && !session.getFirebaseKey().isEmpty())) {
                    holder.btnOpenMaps.setVisibility(View.VISIBLE);
                    holder.btnOpenMaps.setOnClickListener(v -> {
                        String rtText = (session.getSenderRt() != null && !session.getSenderRt().isEmpty())
                                ? (" (RT " + session.getSenderRt() + ")") : "";
                        String mapTitle = displayName + rtText;
                        String catText = (session.getCategory() != null && !session.getCategory().isEmpty())
                                ? session.getCategory() : "Laporan Darurat";
                        String addrText = (session.getSenderAddress() != null && !session.getSenderAddress().isEmpty())
                                ? (" • " + session.getSenderAddress()) : "";
                        EmergencyMapActivity.start(
                                v.getContext(),
                                session.getLatitude(),
                                session.getLongitude(),
                                holder.latestKnownAccuracy,
                                mapTitle,
                                catText + addrText,
                                false,
                                session.getFirebaseKey()
                        );
                    });
                } else {
                    holder.btnOpenMaps.setVisibility(View.GONE);
                }

                if (session.getSenderPhone() != null && !session.getSenderPhone().isEmpty()) {
                    holder.btnCallWarga.setVisibility(View.VISIBLE);
                    holder.btnCallWarga.setOnClickListener(v -> {
                        Intent callIntent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + session.getSenderPhone()));
                        callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            v.getContext().startActivity(callIntent);
                        } catch (Exception e) {
                            Toast.makeText(v.getContext(), "Tidak dapat membuka dialer telepon", Toast.LENGTH_SHORT).show();
                        }
                    });
                } else {
                    holder.btnCallWarga.setVisibility(View.GONE);
                }
            } else {
                holder.cardWargaInfo.setVisibility(View.GONE);
            }

            final int boundSessionId = session.getId();
            repository.getSessionDetails(boundSessionId, (sess, locations, smsLogs) -> {
                holder.itemView.post(() -> {
                    Object tag = holder.itemView.getTag();
                    if (!(tag instanceof Integer) || (Integer) tag != boundSessionId) return;

                    StringBuilder sb = new StringBuilder();
                    if (session.getLatitude() != 0.0 && session.getLongitude() != 0.0) {
                        sb.append("Koordinat Terkini: ")
                          .append(String.format(Locale.US, "%.6f, %.6f", session.getLatitude(), session.getLongitude()))
                          .append("\n");
                    }

                    if (locations != null && !locations.isEmpty()) {
                        LocationLog newest = locations.get(locations.size() - 1);
                        if (newest.getAccuracy() > 0) {
                            holder.latestKnownAccuracy = newest.getAccuracy();
                        }
                        for (LocationLog loc : locations) {
                            String timeStr = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date(loc.getTimestamp()));
                            String accStr = loc.getAccuracy() > 0 ? (" (±" + Math.round(loc.getAccuracy()) + " m)") : "";
                            sb.append("[").append(timeStr).append("] ")
                              .append(String.format(Locale.US, "%.6f, %.6f", loc.getLatitude(), loc.getLongitude()))
                              .append(accStr).append("\n");
                        }
                    }

                    if (smsLogs != null && !smsLogs.isEmpty()) {
                        sb.append("\nRiwayat SMS:\n");
                        for (SmsLog sms : smsLogs) {
                            String timeStr = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date(sms.getTimestamp()));
                            sb.append("[").append(timeStr).append("] ")
                              .append(sms.getContactPhone()).append(" - ")
                              .append(sms.getStatus()).append("\n");
                        }
                    }

                    if (sb.length() == 0) {
                        sb.append("Sinyal tersinkronisasi melalui jaringan SIWARNA.");
                    }

                    holder.tvLocationTimeline.setText(sb.toString().trim());
                });
            });
        }
    }

    @Override
    public int getItemCount() {
        return sessions.size();
    }

    static class HistoryViewHolder extends RecyclerView.ViewHolder {
        final View layoutHeader;
        final LinearLayout layoutDetails;
        final ImageView ivSessionIcon;
        final TextView tvTrigger;
        final TextView tvTime;
        final TextView tvStatus;
        final TextView tvDuration;
        final View cardWargaInfo;
        final TextView tvWargaDetails;
        final View btnOpenMaps;
        final View btnCallWarga;
        final View btnMarkResolved;
        final TextView tvLocationTimeline;
        float latestKnownAccuracy = 0f;

        HistoryViewHolder(View itemView) {
            super(itemView);
            layoutHeader = itemView.findViewById(R.id.layoutHeader);
            layoutDetails = itemView.findViewById(R.id.layoutDetails);
            ivSessionIcon = itemView.findViewById(R.id.ivSessionIcon);
            tvTrigger = itemView.findViewById(R.id.tvSessionTrigger);
            tvTime = itemView.findViewById(R.id.tvSessionTime);
            tvStatus = itemView.findViewById(R.id.tvSessionStatus);
            tvDuration = itemView.findViewById(R.id.tvSessionDuration);
            cardWargaInfo = itemView.findViewById(R.id.cardWargaInfo);
            tvWargaDetails = itemView.findViewById(R.id.tvWargaDetails);
            btnOpenMaps = itemView.findViewById(R.id.btnOpenMaps);
            btnCallWarga = itemView.findViewById(R.id.btnCallWarga);
            btnMarkResolved = itemView.findViewById(R.id.btnMarkResolved);
            tvLocationTimeline = itemView.findViewById(R.id.tvLocationTimeline);
        }
    }
}
