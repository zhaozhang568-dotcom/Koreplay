package com.github.tvbox.osc.cache;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * @author pj567
 * @date :2021/1/7
 * @description:
 */
@Dao
public interface VodRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(VodRecord record);

    @Query("select * from vodRecord where apiUrl=:apiUrl order by updateTime desc, id desc limit :size")
    List<VodRecord> getAll(String apiUrl, int size);

    @Query("SELECT * FROM vodRecord WHERE apiUrl=:apiUrl ORDER BY updateTime DESC, id DESC")
    LiveData<List<VodRecord>> observeHistory(String apiUrl);

    @Query("select * from vodRecord where apiUrl=:apiUrl and `sourceKey`=:sourceKey and `vodId`=:vodId")
    VodRecord getVodRecord(String apiUrl, String sourceKey, String vodId);

    @Query("DELETE FROM vodRecord WHERE apiUrl=:apiUrl AND sourceKey=:sourceKey AND vodId=:vodId")
    void delete(String apiUrl, String sourceKey, String vodId);

    @Delete
    int delete(VodRecord record);

    @Query("select * from vodRecord")
    List<VodRecord> getAllAny();

    @Query("UPDATE vodRecord SET apiUrl=:apiUrl WHERE id=:id")
    void updateApiUrl(int id, String apiUrl);

    @Query("select count(*) from vodRecord where apiUrl=:apiUrl")
    int getCount(String apiUrl);

    @Query("DELETE FROM vodRecord WHERE apiUrl=:apiUrl")
    void deleteAll(String apiUrl);

    /**
     * 保留最新指定条数, 其他删除.
     * @param size 保留条数
     * @return
     */
    @Query("DELETE FROM vodRecord where apiUrl=:apiUrl AND id NOT IN (SELECT id FROM vodRecord WHERE apiUrl=:apiUrl ORDER BY updateTime desc, id desc LIMIT :size)")
    int reserver(String apiUrl, int size);
}
