package com.collabhub.workspace.internal.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceSlugTest {

    @Test
    void generatesReadableSlugFromEnglishName() {
        String slug = WorkspaceSlug.generate("My Team Space");

        assertThat(slug).matches("my-team-space-[0-9a-f]{12}");
    }

    @Test
    void usesWorkspacePrefixWhenNameContainsNoLatinLettersOrDigits() {
        String slug = WorkspaceSlug.generate("我的空间");

        assertThat(slug).matches("workspace-[0-9a-f]{12}");
    }

    @Test
    void generatesDifferentSlugsForTheSameName() {
        String first = WorkspaceSlug.generate("同一个名字");
        String second = WorkspaceSlug.generate("同一个名字");

        assertThat(first).isNotEqualTo(second);
    }
}
