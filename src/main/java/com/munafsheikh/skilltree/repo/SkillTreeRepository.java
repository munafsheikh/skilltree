package com.munafsheikh.skilltree.repo;

import com.munafsheikh.skilltree.domain.SkillTree;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SkillTreeRepository extends JpaRepository<SkillTree, Long> {

    List<SkillTree> findByOwnerIdOrderByNameAsc(Long ownerId);

    Optional<SkillTree> findByIdAndOwnerId(Long id, Long ownerId);

    Optional<SkillTree> findByOwnerIdAndSlug(Long ownerId, String slug);

    boolean existsByOwnerIdAndSlug(Long ownerId, String slug);
}
