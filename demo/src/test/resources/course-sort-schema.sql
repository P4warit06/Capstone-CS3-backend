CREATE DOMAIN IF NOT EXISTS USER_ROLE AS ENUM('student', 'staff', 'admin');
CREATE DOMAIN IF NOT EXISTS REVIEW_STATUS AS ENUM('pending', 'approved', 'flagged', 'hidden', 'deleted');
