package com.fitness.fitness.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fitness.fitness.entity.Community;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface CommunityMapper extends BaseMapper<Community> {
    /** 点赞数增减，delta 为 +1 或 -1，最低减到 0 */
    @Update("UPDATE community SET like_count = GREATEST(like_count + #{delta}, 0) WHERE id = #{id}")
    void addLike(@Param("id") Long id, @Param("delta") int delta);
}