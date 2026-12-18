package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.WorkspaceEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * workspace 表的基础 Mapper；业务规则和事务由 Service 负责。
 *
 * @date 2026-12-18 15:23
 */
@Mapper
public interface WorkspaceMapper extends BaseMapper<WorkspaceEntity> {
}
