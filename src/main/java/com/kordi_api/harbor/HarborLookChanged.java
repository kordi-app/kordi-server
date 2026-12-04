package com.kordi_api.harbor;

import java.util.Map;

public record HarborLookChanged(Long userId, Map<String, String> look) {}
