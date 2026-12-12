package org.sosalerter.app.data.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

import org.sosalerter.app.data.db.dao.ContactDao;
import org.sosalerter.app.data.db.dao.EmergencySessionDao;
import org.sosalerter.app.data.db.dao.LocationLogDao;
import org.sosalerter.app.data.db.dao.SmsLogDao;
import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.data.db.entity.EmergencySession;
import org.sosalerter.app.data.db.entity.LocationLog;
import org.sosalerter.app.data.db.entity.SmsLog;

@Database(entities = {Contact.class, EmergencySession.class, LocationLog.class, SmsLog.class}, version = 2, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {
    private static volatile AppDatabase INSTANCE;

    public abstract ContactDao contactDao();
    public abstract EmergencySessionDao emergencySessionDao();
    public abstract LocationLogDao locationLogDao();
    public abstract SmsLogDao smsLogDao();

    public static AppDatabase getDatabase(final Context context) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(context.getApplicationContext(),
                                    AppDatabase.class, "safety_app_database")
                            .fallbackToDestructiveMigration()
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
