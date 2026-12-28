package com.munafsheikh.skilltree.service;

import static com.munafsheikh.skilltree.domain.TreeNode.Kind.FOLDER;
import static com.munafsheikh.skilltree.domain.TreeNode.Kind.SKILL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.munafsheikh.skilltree.IntegrationTest;
import com.munafsheikh.skilltree.TestSupport;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.service.Views.NodeView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class TreeStructureTest {

    @Autowired UserService users;
    @Autowired TreeService trees;
    @Autowired NodeService nodes;
    @Autowired BuiltInSkillImporter importer;

    AppUser owner;
    Long treeId;

    @BeforeEach
    void setUp() {
        owner = TestSupport.newUser(users);
        treeId = trees.create(owner.getId(), "Ops", null).id();
    }

    private NodeView create(Long parent, com.munafsheikh.skilltree.domain.TreeNode.Kind kind, String name) {
        return nodes.create(owner.getId(), owner.getUsername(), treeId, parent, kind, name, null);
    }

    private java.util.List<String> namesUnder(Long parentId) {
        return nodes.list(owner.getId(), treeId).stream()
                .filter(n -> java.util.Objects.equals(n.parentId(), parentId))
                .sorted(java.util.Comparator.comparingInt(NodeView::position))
                .map(NodeView::name).toList();
    }

    @Test
    void createsFoldersAndSkillsWithPathsAndStarterContent() {
        NodeView devops = create(null, FOLDER, "devops");
        NodeView docker = create(devops.id(), SKILL, "docker");
        assertThat(docker.path()).isEqualTo("devops/docker");
        assertThat(nodes.require(owner.getId(), docker.id()).getContent()).contains("name: docker");
        assertThat(nodes.findByPath(treeId, "/DEVOPS/docker/")).isPresent();
    }

    @Test
    void rejectsDuplicateNamesCaseInsensitivelyAndChildrenOfSkills() {
        NodeView a = create(null, SKILL, "Alpha");
        assertThatThrownBy(() -> create(null, FOLDER, "alpha")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> create(a.id(), SKILL, "child")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void movesWithinAndAcrossFoldersKeepingPositionsDense() {
        NodeView f = create(null, FOLDER, "f");
        create(null, SKILL, "a");
        NodeView b = create(null, SKILL, "b");
        create(null, SKILL, "c");
        nodes.move(owner.getId(), b.id(), null, 0);
        assertThat(namesUnder(null)).containsExactly("b", "f", "a", "c");
        nodes.move(owner.getId(), b.id(), f.id(), null);
        assertThat(namesUnder(null)).containsExactly("f", "a", "c");
        assertThat(namesUnder(f.id())).containsExactly("b");
        assertThat(nodes.list(owner.getId(), treeId)).filteredOn(n -> n.parentId() == null)
                .extracting(NodeView::position).containsExactlyInAnyOrder(0, 1, 2);
    }

    @Test
    void refusesToMoveAFolderIntoItsOwnSubtree() {
        NodeView outer = create(null, FOLDER, "outer");
        NodeView inner = create(outer.id(), FOLDER, "inner");
        assertThatThrownBy(() -> nodes.move(owner.getId(), outer.id(), inner.id(), null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> nodes.move(owner.getId(), outer.id(), outer.id(), null))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void deletingAFolderRemovesItsSubtree() {
        NodeView f = create(null, FOLDER, "f");
        NodeView g = create(f.id(), FOLDER, "g");
        create(g.id(), SKILL, "s");
        create(null, SKILL, "keep");
        nodes.delete(owner.getId(), f.id());
        assertThat(nodes.list(owner.getId(), treeId)).extracting(NodeView::name).containsExactly("keep");
        assertThat(namesUnder(null)).containsExactly("keep");
    }

    @Test
    void otherUsersCannotSeeOrChangeTheTree() {
        NodeView s = create(null, SKILL, "mine");
        AppUser other = TestSupport.newUser(users);
        assertThatThrownBy(() -> nodes.list(other.getId(), treeId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> nodes.rename(other.getId(), s.id(), "x")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> nodes.delete(other.getId(), s.id())).isInstanceOf(NotFoundException.class);
    }

    @Test
    void slugsStayUniquePerOwner() {
        assertThat(trees.create(owner.getId(), "Ops", null).slug()).isEqualTo("ops-2");
    }

    @Test
    void importsTheBundledSkills() throws Exception {
        int count = importer.importInto(owner.getId(), owner.getUsername(), treeId).created();
        assertThat(count).isEqualTo(41);
        assertThat(nodes.findByPath(treeId, "devops/docker")).isPresent();
    }
}
