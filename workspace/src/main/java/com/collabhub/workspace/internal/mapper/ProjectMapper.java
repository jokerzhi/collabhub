package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.ProjectEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code project} 表的数据访问接口。
 *
 * <p>创建使用 BaseMapper 插入并回填自增主键。后续查询必须同时带 workspace_id 和
 * deleted_at 条件，不能只按项目 ID 读取，否则会绕过空间隔离。
 *
 * @date 2026-12-21 14:23
 */
@Mapper
public interface ProjectMapper extends BaseMapper<ProjectEntity> {
}
