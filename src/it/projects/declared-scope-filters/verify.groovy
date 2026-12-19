/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import static org.assertj.core.api.Assertions.assertThat

def expected = [
    "no-test": ["ResourceArtifact-1.0.jar", "mdep510-dep-1.0.jar", "version-range-2.0.jar", "system-lib-1.0.jar"],
    "test-only": ["get-classpath-lib-1.0.jar", "get-classpath-lib-runtime-1.0.jar"],
    "both": ["mdep510-dep-1.0.jar"],
    "threshold": ["ResourceArtifact-1.0.jar"],
    "default": ["ResourceArtifact-1.0.jar", "mdep510-dep-1.0.jar", "version-range-2.0.jar", "system-lib-1.0.jar", "get-classpath-lib-1.0.jar", "get-classpath-lib-runtime-1.0.jar"]
]
expected.each { name, jars ->
    assertThat(new File(basedir, "target/" + name).list().toList()).containsExactlyInAnyOrderElementsOf(jars)
    def listed = new File(basedir, "target/" + name + ".txt").readLines()
            .collect { it.trim() }
            .findAll { it.startsWith("org.apache.maven.its.dependency:") }
            .collect { it.split(":")[1] + "-" + it.split(":")[3] + ".jar" }
    assertThat(listed).containsExactlyInAnyOrderElementsOf(jars)
}
return true
