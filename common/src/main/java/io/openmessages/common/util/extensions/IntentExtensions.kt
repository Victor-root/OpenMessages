/*
 * Copyright (C) 2027 OpenMessages contributors
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
package io.openmessages.common.util.extensions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Names the conversation the screen is to open on, in its data too: extras don't count when Android
 * compares two intents, and it would bring back the screen of another conversation as it was left.
 */
fun Intent.forConversation(threadId: Long): Intent = this
    .setData(Uri.fromParts("conversation", "$threadId", null))
    .putExtra("threadId", threadId)

/**
 * Opens the conversation list, [activity] being its screen, as the app's icon does: a task begun any
 * other way would get one more list on top of it at each tap on the icon
 */
fun Context.listIntent(activity: String): Intent = Intent.makeMainActivity(ComponentName(this, activity))
