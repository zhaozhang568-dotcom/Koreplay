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
public interface VodCollectDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(VodCollect record);

    @Query("select * from vodCollect  order by updateTime desc")
    List<VodCollect> getAll();

    @Query("SELECT * FROM vodCollect ORDER BY updateTime DESC")
    LiveData<List<VodCollect>> observeAll();

    @Query("SELECT EXISTS(SELECT 1 FROM vodCollect WHERE sourceKey = :sourceKey AND vodId = :vodId)")
    LiveData<Boolean> observeSaved(String sourceKey, String vodId);

    @Query("select * from vodCollect where `id`=:id")
    VodCollect getVodCollect(int id);

    @Query("delete from vodCollect where `id`=:id")
    void delete(int id);

    @Query("select * from vodCollect where `sourceKey`=:sourceKey and `vodId`=:vodId")
    VodCollect getVodCollect(String sourceKey, String vodId);

    @Query("UPDATE vodCollect SET name = :name WHERE id = :id")
    int updateName(int id, String name);

    @Query("UPDATE vodCollect SET name = :name, pic = :pic WHERE id = :id")
    int updateMetadata(int id, String name, String pic);

    @Delete
    int delete(VodCollect record);
    
    @Query("DELETE FROM vodCollect")
    void deleteAll();

}