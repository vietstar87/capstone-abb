package vn.abbank.lo.admin.api;

import java.util.List;

public record AccountView(String subject, String username, String email, boolean enabled, List<String> roles) {}
