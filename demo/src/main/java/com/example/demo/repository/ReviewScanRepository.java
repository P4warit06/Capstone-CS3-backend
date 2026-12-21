package com.example.demo.repository;

import com.example.demo.entity.ReviewScan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReviewScanRepository extends JpaRepository<ReviewScan, Integer> {

    List<ReviewScan> findByReviewIdOrderByReviewScanIdAsc(Integer reviewId);
}
