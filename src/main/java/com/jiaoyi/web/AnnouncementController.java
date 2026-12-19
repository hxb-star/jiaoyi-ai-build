package com.jiaoyi.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.announcement.Announcement;
import com.jiaoyi.announcement.AnnouncementService;

/** 公开公告查询，无需登录；只返回公告快照本身。 */
@RestController
@RequestMapping("/api/public/announcements")
public class AnnouncementController {

    private final AnnouncementService announcements;

    public AnnouncementController(AnnouncementService announcements) {
        this.announcements = announcements;
    }

    @GetMapping
    public List<Announcement> list() {
        return announcements.listPublic();
    }

    @GetMapping("/{announcementId}")
    public Announcement detail(@PathVariable long announcementId) {
        return announcements.getPublic(announcementId);
    }
}
