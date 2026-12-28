package com.munafsheikh.skilltree.repo;

import com.munafsheikh.skilltree.domain.TreeNode;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TreeNodeRepository extends JpaRepository<TreeNode, Long> {

    @Query("select n from TreeNode n where n.tree.id = :treeId order by n.position, lower(n.name)")
    List<TreeNode> findByTree(@Param("treeId") Long treeId);

    @Query("""
            select n from TreeNode n
            where n.tree.id = :treeId
              and ((:parentId is null and n.parentId is null) or n.parentId = :parentId)
            order by n.position, lower(n.name)""")
    List<TreeNode> findSiblings(@Param("treeId") Long treeId, @Param("parentId") Long parentId);

    @Query("select n from TreeNode n join fetch n.tree t join fetch t.owner where n.id = :id")
    Optional<TreeNode> findWithTree(@Param("id") Long id);

    /** Compare-and-set content save. Returns 0 when the caller's version is stale. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update TreeNode n set n.content = :content, n.version = n.version + 1, n.updatedAt = CURRENT_TIMESTAMP
            where n.id = :id and n.version = :expectedVersion and n.kind = com.munafsheikh.skilltree.domain.TreeNode.Kind.SKILL""")
    int saveContent(@Param("id") Long id, @Param("expectedVersion") long expectedVersion,
                    @Param("content") String content);

    @Query(value = """
            select n.id from tree_nodes n join skill_trees t on t.id = n.tree_id
            where (t.owner_id = :ownerId
                   or exists (select 1 from tree_shares s where s.tree_id = t.id and s.user_id = :ownerId))
              and n.kind = 'SKILL'
              and (:treeId is null or n.tree_id = :treeId)
              and (to_tsvector('english', n.name || ' ' || coalesce(n.content, '')) @@ plainto_tsquery('english', :q)
                   or n.name ilike '%' || :like || '%' escape '\\')
            order by ts_rank(to_tsvector('english', n.name || ' ' || coalesce(n.content, '')),
                             plainto_tsquery('english', :q)) desc, n.name
            limit :limit""", nativeQuery = true)
    List<Long> search(@Param("ownerId") Long ownerId, @Param("treeId") Long treeId,
                      @Param("q") String q, @Param("like") String like, @Param("limit") int limit);
}
