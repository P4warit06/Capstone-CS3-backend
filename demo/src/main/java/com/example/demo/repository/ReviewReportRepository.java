package com.example.demo.repository;

import com.example.demo.entity.ReviewReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RepositoryRestResource(exported = false)
public interface ReviewReportRepository extends JpaRepository<ReviewReport, Integer> {
    boolean existsByReview_ReviewIdAndReporter_Id(Integer reviewId, Integer reporterId);

    List<ReviewReport> findByReview_ReviewIdOrderByCreatedAtDesc(Integer reviewId);
}
