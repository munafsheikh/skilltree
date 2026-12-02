package com.munafsheikh.skilltree.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class TextRulesTest {

    @Test
    void findsAndRendersSecretReferences() {
        String content = "a ${{ secrets.API_KEY }} b ${{secrets.OTHER}} c ${{ secrets.API_KEY }} ${{ secrets.lower }}";
        assertThat(SecretPlaceholders.referenced(content)).containsExactly("API_KEY", "OTHER");
        var rendered = SecretPlaceholders.render(content, Map.of("API_KEY", "k$1\\"));
        assertThat(rendered.content()).isEqualTo("a k$1\\ b ${{secrets.OTHER}} c k$1\\ ${{ secrets.lower }}");
        assertThat(rendered.missing()).containsExactly("OTHER");
    }

    @Test
    void parsesFrontmatterAndToleratesJunk() {
        var fm = Frontmatter.parse("---\nname: Docker\ndescription: Containers\ntags: [a, b]\n---\n# Body");
        assertThat(fm.name()).isEqualTo("Docker");
        assertThat(fm.description()).isEqualTo("Containers");
        assertThat(fm.tags()).containsExactly("a", "b");
        assertThat(Frontmatter.parse("---\n: : [\n---\n").description()).isNull();
        assertThat(Frontmatter.parse("no frontmatter").tags()).isEmpty();
        assertThat(Frontmatter.parse("---\n!!java.lang.Runtime {}\n---\n").name()).isNull();
    }

    @Test
    void validatesNames() {
        assertThat(Names.node("  docker  ")).isEqualTo("docker");
        assertThatThrownBy(() -> Names.node("a/b")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Names.node("..")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Names.node(" ")).isInstanceOf(BadRequestException.class);
        assertThat(Names.secret("API_KEY_2")).isEqualTo("API_KEY_2");
        assertThatThrownBy(() -> Names.secret("api-key")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> Names.secret("1KEY")).isInstanceOf(BadRequestException.class);
        assertThat(Names.slug("Café Ops & Tools!")).isEqualTo("cafe-ops-tools");
        assertThat(Names.slug("!!!")).isEqualTo("tree");
    }
}
