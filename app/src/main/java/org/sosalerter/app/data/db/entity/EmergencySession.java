package org.sosalerter.app.data.db.entity;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "emergency_sessions")
public class EmergencySession {
    @PrimaryKey(autoGenerate = true)
    private int id;
    private long startTime;
    private long endTime;
    private String triggerType;
    private long duration;
    private String audioPath;
    private String frontPhotoPath;
    private String rearPhotoPath;
    private boolean resolved;

    // Community Cloud RT fields
    private String firebaseKey;
    private String senderName;
    private String senderPhone;
    private String senderRt;
    private String senderAddress;
    private String category;
    private double latitude;
    private double longitude;
    private boolean incoming;

    public EmergencySession() {
        this.startTime = System.currentTimeMillis();
        this.resolved = false;
        this.audioPath = "";
        this.frontPhotoPath = "";
        this.rearPhotoPath = "";
        this.firebaseKey = "";
        this.senderName = "";
        this.senderPhone = "";
        this.senderRt = "";
        this.senderAddress = "";
        this.category = "Darurat";
    }

    @Ignore
    public EmergencySession(long startTime, String triggerType) {
        this();
        this.startTime = startTime;
        this.triggerType = triggerType;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public long getStartTime() {
        return startTime;
    }

    public void setStartTime(long startTime) {
        this.startTime = startTime;
    }

    public long getEndTime() {
        return endTime;
    }

    public void setEndTime(long endTime) {
        this.endTime = endTime;
    }

    public String getTriggerType() {
        return triggerType;
    }

    public void setTriggerType(String triggerType) {
        this.triggerType = triggerType;
    }

    public long getDuration() {
        return duration;
    }

    public void setDuration(long duration) {
        this.duration = duration;
    }

    public String getAudioPath() {
        return audioPath;
    }

    public void setAudioPath(String audioPath) {
        this.audioPath = audioPath;
    }

    public String getFrontPhotoPath() {
        return frontPhotoPath;
    }

    public void setFrontPhotoPath(String frontPhotoPath) {
        this.frontPhotoPath = frontPhotoPath;
    }

    public String getRearPhotoPath() {
        return rearPhotoPath;
    }

    public void setRearPhotoPath(String rearPhotoPath) {
        this.rearPhotoPath = rearPhotoPath;
    }

    public boolean isResolved() {
        return resolved;
    }

    public void setResolved(boolean resolved) {
        this.resolved = resolved;
    }

    public String getFirebaseKey() {
        return firebaseKey;
    }

    public void setFirebaseKey(String firebaseKey) {
        this.firebaseKey = firebaseKey;
    }

    public String getSenderName() {
        return senderName;
    }

    public void setSenderName(String senderName) {
        this.senderName = senderName;
    }

    public String getSenderPhone() {
        return senderPhone;
    }

    public void setSenderPhone(String senderPhone) {
        this.senderPhone = senderPhone;
    }

    public String getSenderRt() {
        return senderRt;
    }

    public void setSenderRt(String senderRt) {
        this.senderRt = senderRt;
    }

    public String getSenderAddress() {
        return senderAddress;
    }

    public void setSenderAddress(String senderAddress) {
        this.senderAddress = senderAddress;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public double getLatitude() {
        return latitude;
    }

    public void setLatitude(double latitude) {
        this.latitude = latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public void setLongitude(double longitude) {
        this.longitude = longitude;
    }

    public boolean isIncoming() {
        return incoming;
    }

    public void setIncoming(boolean incoming) {
        this.incoming = incoming;
    }
}
