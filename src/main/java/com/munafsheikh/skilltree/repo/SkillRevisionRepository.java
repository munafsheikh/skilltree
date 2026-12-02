package com.munafsheikh.skilltree.repo;

import com.munafsheikh.skilltree.domain.SkillRevision;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SkillRevisionRepository extends JpaRepository<SkillRevision, Long> {

    List<SkillRevision> findTop50ByNodeIdOrderByRevisionDesc(Long nodeId);

    Optional<SkillRevision> findByNodeIdAndRevision(Long nodeId, int revision);

    Optional<SkillRevision> findTopByNodeIdOrderByRevisionDesc(Long nodeId);

    @Modifying
    @Query("delete from SkillRevision r where r.nodeId = :nodeId and r.revision <= :maxRevision")
    int deleteUpTo(@Param("nodeId") Long nodeId, @Param("maxRevision") int maxRevision);
}
