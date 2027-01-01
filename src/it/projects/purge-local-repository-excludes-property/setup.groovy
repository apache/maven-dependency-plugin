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

// the dependencies exist only in the local repository, so every run creates them again
for (String artifactId : ["purge-local-repository-excludes-property-purged", "purge-local-repository-excludes-property-kept"]) {
    File dir = new File(localRepositoryPath, "org/apache/maven/its/dependency/$artifactId/1.0")
    dir.mkdirs()
    new File(dir, "$artifactId-1.0.jar").text = "fake jar"
    new File(dir, "$artifactId-1.0.pom").text = """<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>org.apache.maven.its.dependency</groupId>
  <artifactId>$artifactId</artifactId>
  <version>1.0</version>
</project>
"""
}

return true
