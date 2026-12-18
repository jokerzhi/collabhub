package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.WorkspaceMemberEntity;
import org.apache.ibatis.annotations.Mapper;

/** workspace_member 表的基础 Mapper；不在这里实现权限判断。 */
@Mapper
public interface WorkspaceMemberMapper extends BaseMapper<WorkspaceMemberEntity> {
}
