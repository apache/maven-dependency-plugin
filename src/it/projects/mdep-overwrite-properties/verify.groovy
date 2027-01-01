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

void check(String name, boolean releaseReplaced, boolean snapshotReplaced) {
    String release = new File(basedir, "copied/$name/overwrite-properties-release-1.0.jar").text
    String snapshot = new File(basedir, "copied/$name/overwrite-properties-snapshot-1.0-SNAPSHOT.jar").text
    assert release == (releaseReplaced ? "source" : "stale") : "release in " + name
    assert snapshot == (snapshotReplaced ? "source" : "stale") : "snapshot in " + name
}

check("defaults", false, false)
check("releases", true, false)
check("snapshots", false, true)
check("bare-releases", true, false)
check("releases-precedence", false, false)
check("snapshots-precedence", false, false)
check("if-newer-default", true, true)
check("if-newer-off", false, false)
check("if-newer-precedence", true, true)

return true
