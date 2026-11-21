package org.orienteer.jnpm;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;

import org.junit.Assume;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;

/**
 * NPM registry for tests. Every test class should configure {@link JNPMService} through this class.
 * <ul>
 * <li>Default: local server which replays fixtures from src/test/resources/registry. No network.</li>
 * <li>Live (-Plive-tests or -Djnpm.test.live=true): real registry.npmjs.org.</li>
 * </ul>
 * Fixtures are recorded by src/test/record-fixtures.sh: add new packages there.
 */
public final class TestRegistry {
	
	public static final String LIVE_PROPERTY = "jnpm.test.live";
	public static final boolean LIVE = Boolean.getBoolean(LIVE_PROPERTY);
	
	private static final String FIXTURES = "/registry/";
	private static MockWebServer server;
	
	private TestRegistry() {
	}
	
	/**
	 * Configure {@link JNPMService} for tests, if it is not configured yet
	 */
	public static synchronized void configure() {
		if(!JNPMService.isConfigured()) JNPMService.configure(settings().build());
	}
	
	/**
	 * @return settings for tests: registry to use and home directory inside of target/
	 */
	public static synchronized JNPMSettings.JNPMSettingsBuilder settings() {
		//Separate homes: replayed tarballs are cut down and should not be picked up from cache by live tests
		return JNPMSettings.builder()
					.registryUrl(url())
					.homeDirectory(Paths.get("target", LIVE?".jnpm-live":".jnpm"));
	}
	
	/**
	 * Skip current test unless tests are running against real NPM registry
	 */
	public static void assumeLive() {
		Assume.assumeTrue("Needs real NPM registry: run with -Plive-tests", LIVE);
	}
	
	public static synchronized String url() {
		if(LIVE) return JNPMSettings.DEFAULT_REGISTRY_URL;
		if(server==null) {
			try {
				server = new MockWebServer();
				server.setDispatcher(new ReplayDispatcher());
				server.start();
			} catch (IOException e) {
				throw new IllegalStateException("Can't start replaying registry", e);
			}
		}
		return server.url("/").toString();
	}
	
	private static class ReplayDispatcher extends Dispatcher {

		@Override
		public MockResponse dispatch(RecordedRequest request) {
			//Segments are decoded already: "@angular%2fcommon" comes as "@angular/common"
			String path = String.join("/", request.getRequestUrl().pathSegments());
			boolean tarball = path.endsWith(".tgz");
			String fixture = FIXTURES + (path.isEmpty()?"_root.json":(tarball?path:path+".json"));
			try(InputStream is = TestRegistry.class.getResourceAsStream(fixture)) {
				if(is==null) {
					System.err.println("TestRegistry: 404 for /"+path+" - no fixture "+fixture
											+" (see src/test/record-fixtures.sh)");
					return new MockResponse().setResponseCode(404)
								.setHeader("Content-Type", "application/json")
								.setBody("{\"error\":\"Not found\"}");
				}
				Buffer body = new Buffer().readFrom(is);
				if(tarball) return new MockResponse().setHeader("Content-Type", "application/octet-stream").setBody(body);
				//Tarball links should lead back to this server
				String json = body.readString(StandardCharsets.UTF_8)
									.replace(JNPMSettings.DEFAULT_REGISTRY_URL, server.url("/").toString());
				return new MockResponse().setHeader("Content-Type", "application/json").setBody(json);
			} catch (IOException e) {
				return new MockResponse().setResponseCode(500).setBody(String.valueOf(e));
			}
		}
	}
}
