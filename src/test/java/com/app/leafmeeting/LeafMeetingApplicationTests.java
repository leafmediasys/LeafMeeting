package com.app.leafmeeting;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.bootstrap.super-admin.enabled=false")
class LeafMeetingApplicationTests {

	@Test
	void contextLoads() {
	}

}
