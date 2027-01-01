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

import java.time.Instant

long sourceTime = Instant.parse("2020-01-01T00:00:00Z").toEpochMilli()
long olderTime = Instant.parse("2019-01-01T00:00:00Z").toEpochMilli()

Map<String, String> artifacts = ["overwrite-properties-release": "1.0", "overwrite-properties-snapshot": "1.0-SNAPSHOT"]
artifacts.each { artifactId, version ->
    File dir = new File(localRepositoryPath, "org/apache/maven/its/dependency/$artifactId/$version")
    dir.mkdirs()
    File jar = new File(dir, "$artifactId-${version}.jar")
    jar.text = "source"
    assert jar.setLastModified(sourceTime)
    new File(dir, "$artifactId-${version}.pom").text = """<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>org.apache.maven.its.dependency</groupId>
  <artifactId>$artifactId</artifactId>
  <version>$version</version>
</project>
"""
}

// per case, whether the existing file in the destination is newer than the source
Map<String, Boolean> cases = ["defaults": true, "releases": true, "snapshots": true, "bare-releases": true, "releases-precedence": true, "snapshots-precedence": true, "if-newer-default": false, "if-newer-off": false, "if-newer-precedence": false]
cases.each { name, destinationNewer ->
    File dir = new File(basedir, "copied/$name")
    dir.mkdirs()
    artifacts.each { artifactId, version ->
        File stale = new File(dir, "$artifactId-${version}.jar")
        stale.text = "stale"
        if (!destinationNewer) {
            assert stale.setLastModified(olderTime)
        }
    }
}

return true
