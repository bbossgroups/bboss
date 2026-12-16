package org.frameworkset.bulk;
/**
 * Copyright 2008 biaoping.yin
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import org.frameworkset.util.concurrent.ThreadPoolFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * <p>Description: </p>
 * <p></p>
 * <p>Copyright (c) 2018</p>
 * @Date 2019/12/4 14:13
 * @author biaoping.yin
 * @version 1.0
 */
public class CommonBulkProcessor {
	private Logger logger = LoggerFactory.getLogger(CommonBulkProcessor.class);
	private CommonBulkCommand bulkCommand ;
    /**
     * 已追加总记录数据
     */
    private long appendRecords;
	private long totalSize = 0L;
	private long failedSize = 0L;


	private long lastAppendDataTime = -1;
	private Lock r = new ReentrantLock();
	private Lock w = new ReentrantLock();
	public CommonBulkConfig getBulkConfig() {
		return bulkConfig;
	}

	private CommonBulkCommand buildBulkCommand(){

		return new CommonBulkCommand(this);
	}

	private CommonBulkConfig bulkConfig;
	private Flush flush;
	private ExecutorService executor ;

	public BulkAction getBulkAction() {
		return bulkAction;
	}

	private BulkAction bulkAction;

	private volatile boolean inited;
	/**
	 * 0 正常
	 * 1 stop;
	 */
	private volatile int status;
	/**
	 * 停止定时flush线程，只负责线程本身，状态迁移由shutDown完成
	 * @return 等待flush线程退出期间当前线程是否被中断
	 */
	private boolean stopFlushThread(){
		if(flush == null)
			return false;
		try {
			flush.interrupt();
		}
		catch (Exception e){
			logger.warn("flush.interrupt() failed:",e);
		}
		try {
			flush.join();
		} catch (InterruptedException e) {
			logger.warn("wait flush thread stopped interrupted:",e);
			return true;
		}
		return false;
	}

	public CommonBulkProcessor(CommonBulkConfig bulkConfig){
		this.bulkConfig = bulkConfig;
	}

	public  void increamentTotalsize(int totalSize){
        r.lock();
		try {

			this.totalSize = this.totalSize + totalSize;
		}
		finally {
			r.unlock();
		}

	}
	public void init(){
		if(inited)
			return;
		synchronized (this) {
			if(inited)
				return;
			/**
			 * 已经在shutDown之后：不能再创建线程池和flush线程，否则这些线程永远不会被释放
			 */
			if(status == 1)
				throw new CommonBulkProcessorException("Bulk processor[" + bulkConfig.getBulkProcessorName() + "] is Shutdown.");

			this.bulkAction = bulkConfig.getBulkAction();
			executor = ThreadPoolFactory.buildThreadPool(bulkConfig.getBulkProcessorName(),bulkConfig.getBulkRejectMessage(),
					this.bulkConfig.getWorkThreads(),this.bulkConfig.getWorkThreadQueue(),
					this.bulkConfig.getBlockedWaitTimeout()
					,this.bulkConfig.getWarnMultsRejects());
			this.bulkCommand = buildBulkCommand();
	
	//		dataQueue =  new ArrayBlockingQueue<BulkData>(bulkConfig.getBulkQueue());
			if(bulkConfig.getFlushInterval() > 0) {
				flush = new Flush(bulkConfig.getBulkProcessorName() + "-flush-thread");
				flush.start();
			}
			this.inited = true;
		}

	}

	private boolean touchBatchSize(){

		if(this.bulkCommand != null && this.bulkCommand.getBulkDataSize() >= bulkConfig.getBulkSizes()){
			return true;
		}
		else{
			return false;
		}
	}

	public long getLastAppendDataTime(){
		return lastAppendDataTime;
	}
	private void appendBulkData(CommonBulkData bulkData){
        w.lock();
		try {
			
			assertShutdown();
			assertBulkCommand();
//			lastAppendDataTime = System.currentTimeMillis();
//			this.bulkCommand.addBulkData(bulkData);
//			if(this.touchBatchSize()){
//				this.execute(true);
//			}

			_appendBulkData( bulkData);


		}
		finally {
			w.unlock();
		}
	}

	private void _appendBulkData(CommonBulkData bulkData){
        appendRecords ++;
		lastAppendDataTime = System.currentTimeMillis();
		this.bulkCommand.addBulkData(bulkData);
		if(this.touchBatchSize()){
			this.execute(true);
		}
	}
    public long getAppendRecords(){
        return appendRecords;
    }
	private void forceFlush(long flushInterval){
        w.lock();
		try {

			if(bulkCommand == null){
				return;
			}

			long interval = System.currentTimeMillis() - lastAppendDataTime;
			if (interval > flushInterval && bulkCommand.getBulkDataSize() > 0) {
				execute(true);
			}

		}
		finally {
			w.unlock();
		}
	}

	private void forceExecute(){
        w.lock();
		try {


			if (bulkCommand !=null && bulkCommand.getBulkDataSize() > 0) {
				execute(false);
			}

		}
		finally {
			w.unlock();
		}
	}
	/**
	 * @param data
	 */
	public void insertData(Object data){

			assertShutdown();
			CommonBulkData bulkData = new CommonBulkData();
			bulkData.setData(data);
			bulkData.setType(CommonBulkData.INSERT);
			appendBulkData( bulkData);
	}

    /**
     * 通用类型：添加指定类型的数据到bulk队列
     * @param data
     * @param type
     */
    public void appendData(Object data,int type){

        assertShutdown();
        CommonBulkData bulkData = new CommonBulkData();
        bulkData.setData(data);
        bulkData.setType(type);
        appendBulkData( bulkData);
    }


    /**
     * 通用类型：添加指定类型的集合数据到bulk队列
     * @param datas
     * @param type
     */
    public void appendDatas(List<?> datas,int type){

        if(datas == null || datas.size() == 0)
            return;
        assertShutdown();
        w.lock();
        try {

             
            assertShutdown();
			assertBulkCommand();
            for(Object data:datas) {
                CommonBulkData bulkData = new CommonBulkData();
                bulkData.setData(data);
                bulkData.setType(type);
                _appendBulkData( bulkData);
            }

        }
        finally {
            w.unlock();
        }
    }


	/**
	 * ES 1.x,2.x,5.x,6.x,7.x,+
	 * @param data
	 */
	public void updateData(Object data){
//		try {
			assertShutdown();
			CommonBulkData bulkData = new CommonBulkData();
		bulkData.setData(data);
		bulkData.setType(CommonBulkData.UPDATE);
//			this.dataQueue.put(bulkData);
			appendBulkData( bulkData);
//		} catch (InterruptedException e) {
//			logger.info("InterruptedException");
//		}
	}




	/**
	 * ES 1.x,2.x,5.x,6.x,7.x,+
	 * @param data 待删除的文档_id
	 */
	public void deleteData(Object data){
        assertShutdown();
        CommonBulkData bulkData = new CommonBulkData();
		bulkData.setData(data);
		bulkData.setType(CommonBulkData.DELETE);
        appendBulkData( bulkData);

	}



	private void execute(boolean initBuilCommand){
		CommonBulkCommand submitCommand = this.bulkCommand;
		if(initBuilCommand){
			CommonBulkCommand newCommand = this.buildBulkCommand();
			executor.submit(submitCommand);
			bulkCommand = newCommand;
		}
		else{
			executor.submit(submitCommand);
			bulkCommand = null;
		}
	}


	/**
	 * ES 1.x,2.x,5.x,6.x,7.x,+
	 * @param datas
	 */
	public void insertDatas(List<?> datas){
		if(datas == null || datas.size() == 0)
			return;
		assertShutdown();
        w.lock();
		try {

			 
            assertShutdown();
			assertBulkCommand();
			for(Object data:datas) {
				CommonBulkData bulkData = new CommonBulkData();
				bulkData.setData(data);
				bulkData.setType(CommonBulkData.INSERT);
				_appendBulkData( bulkData);
			}

		}
		finally {
			w.unlock();
		}

	}



	/**
	 * ES 1.x,2.x,5.x,6.x,7.x,+
	 * @param datas
	 */
	public void updateDatas( List<?> datas){
		if(datas == null || datas.size() == 0)
			return;
		assertShutdown();
        w.lock();
		try {

			 
            assertShutdown();
			assertBulkCommand();
			for(Object data:datas) {
				CommonBulkData bulkData = new CommonBulkData();
				bulkData.setData(data);
				bulkData.setType(CommonBulkData.UPDATE);
				_appendBulkData( bulkData);
			}

		}
		finally {
			w.unlock();
		}
	}


	public boolean isShutdown(){
		return this.status == 1;
	}
	/**
	 * 累积槽已经被shutdown流程清理（bulkCommand == null）时，继续追加的数据会被直接丢弃，
	 * 因此必须显式抛出异常，避免调用方误以为数据已经进入批处理队列
	 */
	private void assertBulkCommand(){
		if(bulkCommand == null)
			throw new CommonBulkProcessorException("Bulk processor[" + bulkConfig.getBulkProcessorName() + "] is Shutdown.");
	}
	public void assertShutdown(){
		if(isShutdown())
			throw new CommonBulkProcessorException("Bulk processor is Shutdown.");
	}
	/**
	 * ES 1.x,2.x,5.x,6.x,7.x,+
	 * @param datas 待删除的文档_id集合
	 */
	public void deleteDatas(List<?> datas){
		if(datas == null || datas.size() == 0){
			return ;
		}
		assertShutdown();
        w.lock();
		try {

			 
            assertShutdown();
			assertBulkCommand();
			for(Object data :datas) {
				CommonBulkData bulkData = new CommonBulkData();
				bulkData.setData(data);
				bulkData.setType(CommonBulkData.DELETE);
				_appendBulkData( bulkData);
			}
		}
		finally {
			w.unlock();
		}

	}



	public long getFailedSize() {
		return failedSize;
	}

 
	public long getTotalSize() {
		return totalSize;
	}
	public   void increamentFailedSize(int failedSize){
        r.lock();
		try {

			this.failedSize = this.failedSize + failedSize;
		}
		finally {
			r.unlock();
		}
	}

	public int getBulkSizes() {
		return bulkConfig.getBulkSizes();
	}
 
	class Flush extends Thread{
		public Flush(String name){
			super(name);
		}

		@Override
		public void run() {
			long flushInterval = bulkConfig.getFlushInterval();

			while(true) {

				try {
					synchronized (this) {
						wait(flushInterval);
					}
					forceFlush(flushInterval);
					if(!isShutdown()) {
						continue;
					}
					else
					{

						break;
					}



				} catch (InterruptedException e) {
					break;
				}
			}
		}
	}
	/**
	 * 调用shutDown停止方法后，BulkProcessor不会接收新的请求，但是会处理完所有已经进入bulk队列的数据
	 */
	public  void shutDown(){
		boolean initedSnapshot ;
		synchronized(this) {
			if(status == 1)
				return;
			status = 1;
			/**
			 * 与init()在同一监视器内判断inited，保证：
			 * shutDown先执行时，init()会直接抛出异常，不会再创建线程池和flush线程；
			 * init()先执行时，shutDown能拿到已经创建好的线程池并正常关闭
			 */
			initedSnapshot = inited;
		}
		if (!initedSnapshot) {
			if(logger.isInfoEnabled())
				logger.info("BulkProcessor[{}] ShutDown complete, bulk processor has not been initialized.",this.bulkConfig.getBulkProcessorName());
			return;
		}
		if(logger.isInfoEnabled())
			logger.info("BulkProcessor[{}] ShutDown begin.....",this.bulkConfig.getBulkProcessorName());
		boolean interrupted = stopFlushThread();
		try {
			try {
				this.forceExecute();
			}
			catch (Throwable e){
				if(logger.isErrorEnabled())
					logger.error("BulkProcessor["+this.bulkConfig.getBulkProcessorName()+"] flush remaining data before shutdown failed:",e);
			}
			if(executor != null){
				try {
					if(logger.isInfoEnabled())
						logger.info("BulkProcessor["+this.bulkConfig.getBulkProcessorName()+"] thread executor pool ShutDown begin......");
					ThreadPoolFactory.shutdownExecutor(executor);
					if(logger.isInfoEnabled())
						logger.info("ShutDown BulkProcessor["+this.bulkConfig.getBulkProcessorName()+"] thread executor pool ShutDown  complete.");
				}
				catch(Exception e){
					if(logger.isErrorEnabled())
						logger.error("ShutDown BulkProcessor["+this.bulkConfig.getBulkProcessorName()+"] thread executor pool ShutDown failed:",e);
				}
			}
		}
		finally {
			/**
			 * 延后恢复中断状态：避免中断信号打断剩余数据的flush和线程池排空
			 */
			if(interrupted)
				Thread.currentThread().interrupt();
		}
		if(logger.isInfoEnabled())
			logger.info("BulkProcessor[{}] ShutDown complete.",this.bulkConfig.getBulkProcessorName());
	}

}
