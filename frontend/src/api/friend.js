import request from './request'

// 搜索用户（添加好友）
export const searchFriendUsers = (keyword) => request.get('/friend/search', { params: { keyword } })
// 发送好友申请
export const applyFriend = (userId) => request.post(`/friend/apply/${userId}`)
// 收到的好友申请
export const friendRequests = () => request.get('/friend/requests')
export const friendRequestCount = () => request.get('/friend/requests/count')
export const acceptFriend = (id) => request.post(`/friend/request/${id}/accept`)
export const rejectFriend = (id) => request.post(`/friend/request/${id}/reject`)
// 好友列表 / 删除好友
export const friendList = () => request.get('/friend/list')
export const deleteFriend = (friendId) => request.delete(`/friend/${friendId}`)
// 私聊消息
export const friendMessages = (params) => request.get('/friend/messages', { params })
export const sendFriendMessage = (data) => request.post('/friend/message', data)
export const sendFriendImage = (toUserId, file) => {
  const fd = new FormData()
  fd.append('toUserId', toUserId)
  fd.append('file', file)
  return request.post('/friend/message/image', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
}
export const readFriendMessages = (friendId) => request.post(`/friend/read/${friendId}`)
export const friendUnreadCount = () => request.get('/friend/unread')
