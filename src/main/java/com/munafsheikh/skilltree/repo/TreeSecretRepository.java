package com.munafsheikh.skilltree.repo;

import com.munafsheikh.skilltree.domain.TreeSecret;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TreeSecretRepository extends JpaRepository<TreeSecret, Long> {

    List<TreeSecret> findByTreeIdOrderByNameAsc(Long treeId);

    List<TreeSecret> findByKeyIdNot(String keyId);

    Optional<TreeSecret> findByTreeIdAndName(Long treeId, String name);
}
