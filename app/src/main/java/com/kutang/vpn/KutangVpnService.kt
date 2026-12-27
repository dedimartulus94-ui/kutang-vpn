val jsch = JSch()
                val session = jsch.getSession(user, host, port)
                session.setPassword(pass)

                val config = Properties()
                config["StrictHostKeyChecking"] = "no"
                session.setConfig(config)

                session.setSocketFactory(object : SocketFactory {
                    override fun createSocket(host: String?, port: Int): Socket {
                        val socket = Socket(host, port)
                        protect(socket)
                        return socket
                    }

                    override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
                    override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
                })

                session.connect(15000)
                session.setPortForwardingL("127.0.0.1", SOCKS_PORT, "127.0.0.1", 0)
                sshSession = session
                Log.i(TAG, "SSH terhubung & port forward aktif di 127.0.0.1:$SOCKS_PORT")