package com.kymath.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kymath.domain.entity.DailyCheckin;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DailyCheckinMapper extends BaseMapper<DailyCheckin> {
}
