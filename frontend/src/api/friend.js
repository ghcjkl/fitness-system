import request from './request'

export const searchFriendUsers = (keyword) => request.get('/friend/search', { params: { keyword } })
export const applyFriend = (userId) => request.post(`/friend/apply/${userId}`)
export const friendRequests = () => request.get('/friend/requests')
export const friendRequestCount = () => request.get('/friend/requests/count')
export const acceptFriend = (id) => request.post(`/friend/request/${id}/accept`)
export const rejectFriend = (id) => request.post(`/friend/request/${id}/reject`)
export const friendList = () => request.get('/friend/list')
export const deleteFriend = (friendId) => request.delete(`/friend/${friendId}`)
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
