package com.github.tvbox.osc.cache;

import android.text.TextUtils;

import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.data.AppDataBase;
import com.github.tvbox.osc.data.AppDataManager;
import com.google.gson.ExclusionStrategy;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.ApiLinkCrypto;
import com.github.tvbox.osc.util.HistoryHelper;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import com.orhanobut.hawk.Hawk;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * @author pj567
 * @date :2021/1/7
 * @description:
 */
public class RoomDataManger {
    static ExclusionStrategy vodInfoStrategy = new ExclusionStrategy() {
        @Override
        public boolean shouldSkipField(FieldAttributes field) {
            if (field.getDeclaringClass() == VodInfo.class && field.getName().equals("seriesFlags")) {
                return true;
            }
            if (field.getDeclaringClass() == VodInfo.class && field.getName().equals("seriesMap")) {
                return true;
            }
            return false;
        }

        @Override
        public boolean shouldSkipClass(Class<?> clazz) {
            return false;
        }
    };

    private static Gson getVodInfoGson() {
        return new GsonBuilder().addSerializationExclusionStrategy(vodInfoStrategy).create();
    }

    public static String currentHistoryApi() {
        // API_URL 落盘是加密的且每次加密密文都不同，历史分区必须用解密后的稳定地址，
        // 否则重登录/刷新后密文变化，旧历史记录会被孤立、看起来像消失了。
        return HistoryHelper.getApiUrl().trim();
    }

    /** 把旧版按密文/明文地址存的历史记录迁移到当前稳定地址，恢复显示。 */
    public static void migrateLegacyHistoryApi() {
        String current = currentHistoryApi();
        if (current.isEmpty()) return;
        AppDataBase database = AppDataManager.get();
        database.runInTransaction(() -> {
            VodRecordDao dao = database.getVodRecordDao();
            for (VodRecord record : dao.getAllAny()) {
                String stored = record.apiUrl == null ? "" : record.apiUrl.trim();
                if (stored.equals(current)) continue;
                if (!ApiLinkCrypto.decryptFromStorage(stored).trim().equals(current)) continue;
                VodRecord existing = dao.getVodRecord(current, record.sourceKey, record.vodId);
                if (existing == null) {
                    dao.updateApiUrl(record.getId(), current);
                } else if (record.updateTime > existing.updateTime) {
                    dao.delete(existing);
                    dao.updateApiUrl(record.getId(), current);
                } else {
                    dao.delete(record);
                }
            }
        });
    }

    public static void insertVodRecord(String sourceKey, VodInfo vodInfo) {
        insertVodRecord(currentHistoryApi(), sourceKey, vodInfo);
    }

    public static void insertVodRecord(String apiUrl, String sourceKey, VodInfo vodInfo) {
        AppDataBase database = AppDataManager.get();
        database.runInTransaction(() -> saveHistory(database.getVodRecordDao(), apiUrl, sourceKey, vodInfo));
    }

    private static void saveHistory(VodRecordDao dao, String apiUrl, String sourceKey, VodInfo vodInfo) {
        if (Hawk.get(HawkConfig.HISTORY_MERGE, false)) {
            removeSameNameVodRecords(dao, apiUrl, sourceKey, vodInfo);
        }
        VodRecord record = dao.getVodRecord(apiUrl, sourceKey, vodInfo.id);
        if (record == null) {
            record = new VodRecord();
            record.apiUrl = apiUrl;
        }
        record.sourceKey = sourceKey;
        record.vodId = vodInfo.id;
        record.updateTime = System.currentTimeMillis();
        record.dataJson = getVodInfoGson().toJson(vodInfo);
        dao.insert(record);
    }

    public static VodInfo getVodInfo(String sourceKey, String vodId) {
        return getVodInfo(currentHistoryApi(), sourceKey, vodId);
    }

    public static VodInfo getVodInfo(String apiUrl, String sourceKey, String vodId) {
        VodRecord record = AppDataManager.get().getVodRecordDao().getVodRecord(apiUrl, sourceKey, vodId);
        try {
            if (record != null && record.dataJson != null && !TextUtils.isEmpty(record.dataJson)) {
                VodInfo vodInfo = getVodInfoGson().fromJson(record.dataJson, new TypeToken<VodInfo>() {
                }.getType());
                if (vodInfo.name == null)
                    return null;
                return vodInfo;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    public static void deleteVodRecord(String sourceKey, VodInfo vodInfo) {
        AppDataManager.get().getVodRecordDao().delete(currentHistoryApi(), sourceKey, vodInfo.id);
    }

    public static List<VodInfo> getAllVodRecord(int limit) {
        migrateLegacyHistoryApi();
        VodRecordDao dao = AppDataManager.get().getVodRecordDao();
        String apiUrl = currentHistoryApi();
        Integer index = Hawk.get(HawkConfig.HISTORY_NUM, 0);
        Integer hisNum = HistoryHelper.getHisNum(index);
        List<VodRecord> recordList = dao.getAll(apiUrl, Integer.MAX_VALUE);
        List<VodInfo> vodInfoList = new ArrayList<>();
        boolean historyMerge = Hawk.get(HawkConfig.HISTORY_MERGE, false);
        Set<String> historyNames = historyMerge ? new HashSet<String>() : null;
        if (recordList != null) {
            for (VodRecord record : recordList) {
                VodInfo info = null;
                try {
                    if (record.dataJson != null && !TextUtils.isEmpty(record.dataJson)) {
                        info = getVodInfoGson().fromJson(record.dataJson, new TypeToken<VodInfo>() {
                        }.getType());
                        info.sourceKey = record.sourceKey;
                        if (info.name == null)
                            info = null;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
                String name = getVodRecordName(info);
                if (info != null) {
                    if (!historyMerge || TextUtils.isEmpty(name) || historyNames.add(name)) {
                        vodInfoList.add(info);
                    }
                }
            }
        }
        if (dao.getCount(apiUrl) > hisNum) {
            dao.reserver(apiUrl, hisNum);
        }
        int size = Math.min(vodInfoList.size(), Math.min(limit, hisNum));
        return new ArrayList<>(vodInfoList.subList(0, size));
    }

    private static void removeSameNameVodRecords(VodRecordDao dao, String apiUrl, String sourceKey, VodInfo vodInfo) {
        String name = getVodRecordName(vodInfo);
        if (TextUtils.isEmpty(name)) return;
        for (VodRecord record : dao.getAll(apiUrl, Integer.MAX_VALUE)) {
            if (TextUtils.equals(sourceKey, record.sourceKey) && TextUtils.equals(vodInfo.id, record.vodId)) {
                continue;
            }
            try {
                VodInfo history = getVodInfoGson().fromJson(record.dataJson, new TypeToken<VodInfo>() {
                }.getType());
                if (TextUtils.equals(name, getVodRecordName(history))) {
                    dao.delete(record);
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static String getVodRecordName(VodInfo vodInfo) {
        return vodInfo == null || vodInfo.name == null ? "" : vodInfo.name.trim();
    }

    public static void setVodCollect(String sourceKey, VodInfo info, boolean saved) {
        AppDataManager.get().runInTransaction(() -> {
            if (saved) insertVodCollect(sourceKey, info);
            else deleteVodCollect(sourceKey, info);
        });
    }

    public static void insertVodCollect(String sourceKey, VodInfo vodInfo) {
        VodCollect record = AppDataManager.get().getVodCollectDao().getVodCollect(sourceKey, vodInfo.id);
        if (record != null) {
            return;
        }
        record = new VodCollect();
        record.sourceKey = sourceKey;
        record.vodId = vodInfo.id;
        record.updateTime = System.currentTimeMillis();
        record.name = vodInfo.name;
        record.pic = vodInfo.pic;
        AppDataManager.get().getVodCollectDao().insert(record);
    }

    public static void deleteVodCollect(int id) {
        AppDataManager.get().getVodCollectDao().delete(id);
    }

    public static boolean updateVodCollectName(int id, String name) {
        if (name == null) return false;
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return false;
        return AppDataManager.get().getVodCollectDao().updateName(id, trimmed) > 0;
    }

    public static boolean updateVodCollectMetadata(int id, String name, String pic) {
        String safeName = name == null ? "" : name.trim();
        String safePic = pic == null ? "" : pic.trim();
        return AppDataManager.get().getVodCollectDao().updateMetadata(id, safeName, safePic) > 0;
    }

    public static VodCollect getVodCollect(String sourceKey, String vodId) {
        return AppDataManager.get().getVodCollectDao().getVodCollect(sourceKey, vodId);
    }

    public static void deleteVodCollect(String sourceKey, VodInfo vodInfo) {
        VodCollect record = AppDataManager.get().getVodCollectDao().getVodCollect(sourceKey, vodInfo.id);
        if (record != null) {
            AppDataManager.get().getVodCollectDao().delete(record);
        }
    }
    
    public static void deleteVodCollectAll() {
        AppDataManager.get().getVodCollectDao().deleteAll();
    }

    public static void deleteVodRecordAll() {
        AppDataManager.get().getVodRecordDao().deleteAll(currentHistoryApi());
    }

    public static boolean isVodCollect(String sourceKey, String vodId) {
        VodCollect record = AppDataManager.get().getVodCollectDao().getVodCollect(sourceKey, vodId);
        return record != null;
    }

    public static List<VodCollect> getAllVodCollect() {
        return AppDataManager.get().getVodCollectDao().getAll();
    }
}
