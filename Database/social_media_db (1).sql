-- phpMyAdmin SQL Dump
-- version 5.2.1
-- https://www.phpmyadmin.net/
--
-- Host: 127.0.0.1
-- Generation Time: Dec 26, 2026 at 04:41 PM
-- Server version: 10.4.32-MariaDB
-- PHP Version: 8.2.12

SET SQL_MODE = "NO_AUTO_VALUE_ON_ZERO";
START TRANSACTION;
SET time_zone = "+00:00";


/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;

--
-- Database: `social_media_db`
--

-- --------------------------------------------------------

--
-- Table structure for table `activity_history`
--

CREATE TABLE `activity_history` (
  `activity_id` bigint(20) NOT NULL,
  `username` varchar(30) NOT NULL,
  `event_time` bigint(20) NOT NULL,
  `activity_kind` varchar(30) NOT NULL,
  `description` text NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Dumping data for table `activity_history`
--

INSERT INTO `activity_history` (`activity_id`, `username`, `event_time`, `activity_kind`, `description`) VALUES
(121, 'amin', 1798299314894, 'SYSTEM', 'Profile created'),
(122, 'amin', 1798299314981, 'SYSTEM', 'Opened profile'),
(123, 'amin', 1798299334447, 'POST', 'Published post #1: \"I am a student\"'),
(124, 'amin', 1798299339414, 'POST', 'Published post #2: \"i am a prgrammer\"'),
(125, 'amin', 1798299343009, 'POST', 'Deleted post #2'),
(126, 'amin', 1798299353179, 'POST', 'Published post #3: \"i am a programmer\"'),
(127, 'amin', 1798299357837, 'FOLLOWER', 'Added follower @huziafa'),
(128, 'amin', 1798299359527, 'FOLLOWER', 'Added follower @hanan'),
(129, 'amin', 1798299361454, 'FOLLOWER', 'Added follower @arshad'),
(130, 'amin', 1798299366369, 'REQUEST', 'Queued FOLLOW request #1 from @arshad'),
(131, 'amin', 1798299376147, 'REQUEST', 'Queued FOLLOW request #2 from @huziafa'),
(132, 'amin', 1798299376833, 'REQUEST', 'Processed FOLLOW request #1 from @arshad (already a follower)'),
(133, 'amin', 1798299377002, 'REQUEST', 'Processed FOLLOW request #2 from @huziafa (already a follower)'),
(134, 'amin', 1798299389803, 'SYSTEM', 'Opened profile');

-- --------------------------------------------------------

--
-- Table structure for table `followers`
--

CREATE TABLE `followers` (
  `username` varchar(30) NOT NULL,
  `handle` varchar(30) NOT NULL,
  `since_at` bigint(20) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Dumping data for table `followers`
--

INSERT INTO `followers` (`username`, `handle`, `since_at`) VALUES
('amin', 'arshad', 1798299361454),
('amin', 'hanan', 1798299359527),
('amin', 'huziafa', 1798299357837);

-- --------------------------------------------------------

--
-- Table structure for table `posts`
--

CREATE TABLE `posts` (
  `username` varchar(30) NOT NULL,
  `post_id` int(11) NOT NULL,
  `created_at` bigint(20) NOT NULL,
  `content` text NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Dumping data for table `posts`
--

INSERT INTO `posts` (`username`, `post_id`, `created_at`, `content`) VALUES
('amin', 1, 1798299334444, 'I am a student'),
('amin', 3, 1798299353179, 'i am a programmer');

-- --------------------------------------------------------

--
-- Table structure for table `processed_requests`
--

CREATE TABLE `processed_requests` (
  `username` varchar(30) NOT NULL,
  `request_id` int(11) NOT NULL,
  `sender` varchar(100) NOT NULL,
  `request_type` varchar(20) NOT NULL,
  `detail` text NOT NULL,
  `created_at` bigint(20) NOT NULL,
  `processed_at` bigint(20) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Dumping data for table `processed_requests`
--

INSERT INTO `processed_requests` (`username`, `request_id`, `sender`, `request_type`, `detail`, `created_at`, `processed_at`) VALUES
('amin', 1, 'arshad', 'FOLLOW', 'hi', 1798299366366, 1798299376830),
('amin', 2, 'huziafa', 'FOLLOW', 'hello', 1798299376147, 1798299377002);

-- --------------------------------------------------------

--
-- Table structure for table `profiles`
--

CREATE TABLE `profiles` (
  `username` varchar(30) NOT NULL,
  `display_name` varchar(50) NOT NULL,
  `bio` varchar(500) NOT NULL DEFAULT '',
  `created_at` bigint(20) NOT NULL,
  `updated_at` timestamp NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
  `snapshot` longtext NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Dumping data for table `profiles`
--

INSERT INTO `profiles` (`username`, `display_name`, `bio`, `created_at`, `updated_at`, `snapshot`) VALUES
('amin', 'Bilal', 'I am a programmer', 1798299314894, '2026-12-26 10:36:35', 'VERSION|2\r\nPROFILE|Bilal|amin|I am a programmer|1798299314894\r\nCOUNTERS|4|3\r\nPOST|1|1798299334444|I am a student\r\nPOST|3|1798299353179|i am a programmer\r\nFOLLOWER|huziafa|1798299357837\r\nFOLLOWER|hanan|1798299359527\r\nFOLLOWER|arshad|1798299361454\r\nPROCESSED|1|arshad|FOLLOW|hi|1798299366366|1798299376830\r\nPROCESSED|2|huziafa|FOLLOW|hello|1798299376147|1798299377002\r\nACTIVITY|1798299314894|SYSTEM|Profile created\r\nACTIVITY|1798299314981|SYSTEM|Opened profile\r\nACTIVITY|1798299334447|POST|Published post #1: \"I am a student\"\r\nACTIVITY|1798299339414|POST|Published post #2: \"i am a prgrammer\"\r\nACTIVITY|1798299343009|POST|Deleted post #2\r\nACTIVITY|1798299353179|POST|Published post #3: \"i am a programmer\"\r\nACTIVITY|1798299357837|FOLLOWER|Added follower @huziafa\r\nACTIVITY|1798299359527|FOLLOWER|Added follower @hanan\r\nACTIVITY|1798299361454|FOLLOWER|Added follower @arshad\r\nACTIVITY|1798299366369|REQUEST|Queued FOLLOW request #1 from @arshad\r\nACTIVITY|1798299376147|REQUEST|Queued FOLLOW request #2 from @huziafa\r\nACTIVITY|1798299376833|REQUEST|Processed FOLLOW request #1 from @arshad (already a follower)\r\nACTIVITY|1798299377002|REQUEST|Processed FOLLOW request #2 from @huziafa (already a follower)\r\nACTIVITY|1798299389803|SYSTEM|Opened profile\r\n');

-- --------------------------------------------------------

--
-- Table structure for table `requests`
--

CREATE TABLE `requests` (
  `username` varchar(30) NOT NULL,
  `request_id` int(11) NOT NULL,
  `sender` varchar(100) NOT NULL,
  `request_type` varchar(20) NOT NULL,
  `detail` text NOT NULL,
  `created_at` bigint(20) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Indexes for dumped tables
--

--
-- Indexes for table `activity_history`
--
ALTER TABLE `activity_history`
  ADD PRIMARY KEY (`activity_id`),
  ADD KEY `idx_activity_user_time` (`username`,`event_time`);

--
-- Indexes for table `followers`
--
ALTER TABLE `followers`
  ADD PRIMARY KEY (`username`,`handle`);

--
-- Indexes for table `posts`
--
ALTER TABLE `posts`
  ADD PRIMARY KEY (`username`,`post_id`);

--
-- Indexes for table `processed_requests`
--
ALTER TABLE `processed_requests`
  ADD PRIMARY KEY (`username`,`request_id`);

--
-- Indexes for table `profiles`
--
ALTER TABLE `profiles`
  ADD PRIMARY KEY (`username`);

--
-- Indexes for table `requests`
--
ALTER TABLE `requests`
  ADD PRIMARY KEY (`username`,`request_id`);

--
-- AUTO_INCREMENT for dumped tables
--

--
-- AUTO_INCREMENT for table `activity_history`
--
ALTER TABLE `activity_history`
  MODIFY `activity_id` bigint(20) NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=135;

--
-- Constraints for dumped tables
--

--
-- Constraints for table `activity_history`
--
ALTER TABLE `activity_history`
  ADD CONSTRAINT `fk_activity_profile` FOREIGN KEY (`username`) REFERENCES `profiles` (`username`) ON DELETE CASCADE;

--
-- Constraints for table `followers`
--
ALTER TABLE `followers`
  ADD CONSTRAINT `fk_followers_profile` FOREIGN KEY (`username`) REFERENCES `profiles` (`username`) ON DELETE CASCADE;

--
-- Constraints for table `posts`
--
ALTER TABLE `posts`
  ADD CONSTRAINT `fk_posts_profile` FOREIGN KEY (`username`) REFERENCES `profiles` (`username`) ON DELETE CASCADE;

--
-- Constraints for table `processed_requests`
--
ALTER TABLE `processed_requests`
  ADD CONSTRAINT `fk_processed_profile` FOREIGN KEY (`username`) REFERENCES `profiles` (`username`) ON DELETE CASCADE;

--
-- Constraints for table `requests`
--
ALTER TABLE `requests`
  ADD CONSTRAINT `fk_requests_profile` FOREIGN KEY (`username`) REFERENCES `profiles` (`username`) ON DELETE CASCADE;
COMMIT;

/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
