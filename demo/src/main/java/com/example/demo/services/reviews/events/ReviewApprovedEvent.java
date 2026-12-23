package com.example.demo.services.reviews.events;

/**
 * รีวิวเปลี่ยนเป็น approved (AI ผ่าน / ไม่มี comment / Staff approve หรือ unhide)
 * hook สำหรับ Sprint 4 (ให้แต้ม) — listener ต้อง idempotent เพราะรีวิวเดิมอาจ approved ซ้ำหลัง unhide
 */
public record ReviewApprovedEvent(Integer reviewId) {}
