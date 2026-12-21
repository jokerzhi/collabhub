package com.collabhub.platform.project;

/**
 * 当前用户对某个项目的有效访问权限。
 *
 * @param workspaceId 项目所属空间
 * @param projectId 项目 ID
 * @param role OWNER / ADMIN / MEMBER / READER / WRITER / MANAGER
 *
 * @date 2026-12-21 15:32
 */
public record ProjectAccess(long workspaceId, long projectId, String role) {
}
