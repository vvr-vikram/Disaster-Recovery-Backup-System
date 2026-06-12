package com.enterprise.backup.repository;

import com.enterprise.backup.entity.UserFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserFileRepository extends JpaRepository<UserFile, Long> {
    
    // Find all files that are not deleted
    List<UserFile> findByIsDeletedFalse();
    
    // Find file by its relative path
    Optional<UserFile> findByFilePathAndIsDeletedFalse(String filePath);

    // Find file by name (ignoring path)
    List<UserFile> findByFileNameContainingAndIsDeletedFalse(String fileName);
}
