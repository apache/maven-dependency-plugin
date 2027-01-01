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

// what each goal logs when it runs
Map<String, String> markers = [
    "tree": "org.apache.maven.its.dependency:scope-root:jar:1.0",
    "analyze-exclusions": "No problems with dependencies exclusions",
    "display-ancestors": "No Ancestor POMs!",
    "purge-local-repository": "No artifacts included for purge for project: skip-properties"
]

Map<String, List<Boolean>> runs = [:].withDefault { [] }
String buildLog = new File(basedir, "build.log").getText("UTF-8")
buildLog.split(/(?m)^\[INFO\] --- /).drop(1).each { section ->
    def banner = (section =~ /^\S+:([a-z-]+) \(/)
    assert banner.find() : "Unexpected banner: " + section.readLines().first()
    String goal = banner.group(1)
    runs[goal] << section.contains(markers[goal])
}

// whether the goal ran: without a skip property, then with skip, mdep.skip and mdep.analyze.skip
assert runs["tree"] == [true, false, false, true]
assert runs["purge-local-repository"] == [true, false, false, true]
assert runs["analyze-exclusions"] == [true, true, false, false]
assert runs["display-ancestors"] == [true, true, false, true]

return true
