package com.munafsheikh.skilltree.repo;

import com.munafsheikh.skilltree.domain.TreeShare;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TreeShareRepository extends JpaRepository<TreeShare, Long> {

    List<TreeShare> findByTreeId(Long treeId);

    List<TreeShare> findByUserId(Long userId);

    Optional<TreeShare> findByTreeIdAndUserId(Long treeId, Long userId);
}
