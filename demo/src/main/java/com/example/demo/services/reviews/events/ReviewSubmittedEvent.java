package com.example.demo.services.reviews.events;

/** SCRUM-298: รีวิวใหม่ (มี comment) ถูกบันทึกเป็น pending — ส่งให้ AI Scanner ตรวจหลัง commit */
public record ReviewSubmittedEvent(Integer reviewId) {}
