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

def resolvedPlugins = new File(basedir, "target/resolved.txt").text
def resolvedWithParents = new File(basedir, "target/resolved-with-parents.txt").text
def buildLog = new File(basedir, "build.log").getText("UTF-8")

for (name in ["plugin-repo-plugin", "plugin-repo-dependency", "plugin-repo-extra"]) {
    assert resolvedPlugins.contains("org.apache.maven.its.dependency:${name}:jar:1.0") : "Not resolved: ${name}"
    assert buildLog.contains("[INFO]       ${name}-1.0.jar") : "Not resolved by go-offline: ${name}"
    assert resolvedWithParents.contains("org.apache.maven.its.dependency:${name}:jar:1.0") : "Not resolved with includeParents: ${name}"
}

// with includeParents nothing is requested again: the parents are looked up in the plugin repositories as well
def withParents = buildLog.substring(buildLog.lastIndexOf(":resolve-plugins (default-cli)"))
assert !(withParents =~ /Downloading from \S+: \S+\/its\/dependency\/plugin-repo-/).find() : "includeParents requested a plugin dependency again"
